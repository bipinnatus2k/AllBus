package io.allbus.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.SettingKind
import io.allbus.core.backend.SettingSpec
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.ThemeColor
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore("allbus_settings")

/** 提醒声音标识的默认值(本轮不做声音选择界面,只存标识)。 */
const val DEFAULT_REMINDER_SOUND = "default"

/**
 * 免打扰时段;开始/结束是当日分钟数(0..1439),跨午夜时 [startMinuteOfDay] > [endMinuteOfDay]。
 * 默认 23:00 – 07:00,默认启用(设计稿显示该时段已配置)。
 */
data class QuietHours(
    val enabled: Boolean = true,
    val startMinuteOfDay: Int = 23 * 60,
    val endMinuteOfDay: Int = 7 * 60,
)

/**
 * 激活后端/插件启停/每后端配置(docs/architecture.md §11)。
 * 构造器接受 [DataStore],Context 便捷构造器供 Koin 装配;测试可注入文件型 DataStore。
 */
@Suppress("TooManyFunctions") // 扁平键值门面:每个设置项一读一写,函数数随设置项增长;拆类会拆散同一份 DataStore
class SettingsStore(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.settingsDataStore)

    private fun key(name: String) = stringPreferencesKey(name)

    /** 读失败(损坏/不可读)降级为空配置,不让设置页或后端加载崩溃。 */
    private val safeData: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    /** 激活后端 id(BackendId.raw)。 */
    suspend fun activeBackendId(): String? =
        safeData.first()[key(KEY_ACTIVE_BACKEND)]

    fun activeBackendIdFlow(): Flow<String?> =
        safeData.map { it[key(KEY_ACTIVE_BACKEND)] }

    suspend fun setActiveBackendId(id: String) {
        dataStore.edit { it[key(KEY_ACTIVE_BACKEND)] = id }
    }

    /** 插件启用状态(未记录 = 启用)。 */
    suspend fun isPluginEnabled(pluginId: String): Boolean =
        safeData.first()[key("$KEY_PLUGIN_ENABLED.$pluginId")] != "false"

    suspend fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        dataStore.edit {
            if (enabled) {
                it.remove(key("$KEY_PLUGIN_ENABLED.$pluginId"))
            } else {
                it[key("$KEY_PLUGIN_ENABLED.$pluginId")] = "false"
            }
        }
    }

    /** 每后端配置(values/SECRETS 均为明文 DataStore;Keystore 加密为 hardening 后续项)。 */
    suspend fun backendConfig(manifest: BackendManifest): ProviderConfig {
        val prefs = safeData.first()
        fun stored(spec: SettingSpec) =
            prefs[key("${KEY_CONFIG_PREFIX}${manifest.id.raw}.${spec.key}")] ?: ""
        val values = manifest.settings
            .filter { it.kind != SettingKind.SECRET && it.kind != SettingKind.PASSWORD }
            .associate { it.key to stored(it) }
        val secrets = manifest.settings
            .filter { it.kind == SettingKind.SECRET }
            .associate { it.key to stored(it) }
        val configSecrets = manifest.settings
            .filter { it.kind == SettingKind.PASSWORD }
            .associate { it.key to stored(it) }
        return ProviderConfig(
            values = values.filterValues { it.isNotEmpty() },
            secrets = secrets.filterValues { it.isNotEmpty() },
            configSecrets = configSecrets.filterValues { it.isNotEmpty() },
        )
    }

    suspend fun setBackendValue(backendId: String, key: String, value: String) {
        dataStore.edit {
            val k = key("$KEY_CONFIG_PREFIX$backendId.$key")
            if (value.isBlank()) it.remove(k) else it[k] = value
        }
    }

    suspend fun setBackendSecret(backendId: String, key: String, value: String) {
        // SECRET/PASSWORD 与普通值同库明文存储(Keystore 加密为后续 hardening);键名区分前缀以便审计
        dataStore.edit {
            val k = key("$KEY_CONFIG_PREFIX$backendId.$key")
            if (value.isBlank()) it.remove(k) else it[k] = value
        }
    }

    suspend fun refreshIntervalOverrideMs(): Long? =
        safeData.first()[key(KEY_REFRESH_OVERRIDE)]?.toLongOrNull()

    suspend fun setRefreshIntervalOverrideMs(ms: Long?) {
        dataStore.edit {
            if (ms == null) {
                it.remove(key(KEY_REFRESH_OVERRIDE))
            } else {
                it[key(KEY_REFRESH_OVERRIDE)] = ms.toString()
            }
        }
    }

    // ── 城市目录快照(docs/multi-backend.md §6.1)─────────────────────────────────
    // 每后端一份 JSON + 取回时刻。只被成功结果写入;读失败/损坏 → null(仓库按"无缓存"处理,
    // 等价于首次拉取),不让坏快照阻断选城。

    suspend fun cityDirectorySnapshot(backendId: String): Pair<String, Long>? {
        val prefs = safeData.first()
        val json = prefs[key("$KEY_CITY_DIR.$backendId")] ?: return null
        return Pair(json, prefs[key("$KEY_CITY_DIR_AT.$backendId")]?.toLongOrNull() ?: 0L)
    }

    suspend fun setCityDirectorySnapshot(backendId: String, json: String, fetchedAtMs: Long) {
        dataStore.edit {
            it[key("$KEY_CITY_DIR.$backendId")] = json
            it[key("$KEY_CITY_DIR_AT.$backendId")] = fetchedAtMs.toString()
        }
    }

    // ── 通知设置(docs/v3-design-alignment-plan.md §3.3 S5)──────────────────────
    // 三个全局开关只决定「是否推送」,不隐藏 App 内公告;默认值按方案表。

    /** 到站提醒(关注线路/站点的实时到站推送),默认开。 */
    fun arrivalAlertsEnabledFlow(): Flow<Boolean> = boolFlow(KEY_ARRIVAL_ALERTS_ENABLED, default = true)

    suspend fun setArrivalAlertsEnabled(enabled: Boolean) = setBool(KEY_ARRIVAL_ALERTS_ENABLED, enabled)

    /** 运营变动(已关注线路/站点的公告类推送),默认开;关闭后公告页照常显示。 */
    fun operationalAlertsEnabledFlow(): Flow<Boolean> = boolFlow(KEY_OPERATIONAL_ALERTS_ENABLED, default = true)

    suspend fun setOperationalAlertsEnabled(enabled: Boolean) = setBool(KEY_OPERATIONAL_ALERTS_ENABLED, enabled)

    /** 服务通知(产品更新/隐私与协议更新等非出行必需消息),默认关,需主动开启。 */
    fun serviceAlertsEnabledFlow(): Flow<Boolean> = boolFlow(KEY_SERVICE_ALERTS_ENABLED, default = false)

    suspend fun setServiceAlertsEnabled(enabled: Boolean) = setBool(KEY_SERVICE_ALERTS_ENABLED, enabled)

    /**
     * 提前提醒的站数,默认 2(设计稿「提前 2 站」)。
     * 越界值按 1..20 截断:提醒至少提前 1 站,避免写成 0 后语义与「到站即提醒」混淆。
     */
    fun alertLeadStopsFlow(): Flow<Int> = intFlow(KEY_ALERT_LEAD_STOPS, default = 2, range = 1..20)

    suspend fun setAlertLeadStops(stops: Int) = setInt(KEY_ALERT_LEAD_STOPS, stops, range = 1..20)

    /**
     * 提前提醒的分钟数,默认 1(现有提醒配置面板 1/3/5 分钟的首项)。
     * 已存在规则的 `leadMinutes` 仍是判断依据;这里存的是全局默认值,
     * 供新规则与通知设置页展示使用,不反向改写已有规则。
     */
    fun alertLeadMinutesFlow(): Flow<Int> = intFlow(KEY_ALERT_LEAD_MINUTES, default = 1, range = 1..60)

    suspend fun setAlertLeadMinutes(minutes: Int) = setInt(KEY_ALERT_LEAD_MINUTES, minutes, range = 1..60)

    /** 免打扰时段,默认 23:00 – 07:00 且启用。 */
    fun quietHoursFlow(): Flow<QuietHours> = safeData.map { prefs ->
        QuietHours(
            enabled = prefs[key(KEY_QUIET_HOURS_ENABLED)]?.toBooleanStrictOrNull() ?: true,
            startMinuteOfDay = (prefs[key(KEY_QUIET_HOURS_START)]?.toIntOrNull() ?: 23 * 60)
                .coerceIn(MINUTE_OF_DAY),
            endMinuteOfDay = (prefs[key(KEY_QUIET_HOURS_END)]?.toIntOrNull() ?: 7 * 60)
                .coerceIn(MINUTE_OF_DAY),
        )
    }

    suspend fun setQuietHours(hours: QuietHours) {
        dataStore.edit {
            it[key(KEY_QUIET_HOURS_ENABLED)] = hours.enabled.toString()
            it[key(KEY_QUIET_HOURS_START)] = hours.startMinuteOfDay.coerceIn(MINUTE_OF_DAY).toString()
            it[key(KEY_QUIET_HOURS_END)] = hours.endMinuteOfDay.coerceIn(MINUTE_OF_DAY).toString()
        }
    }

    /** 提醒声音标识,默认 [DEFAULT_REMINDER_SOUND];空串回退默认值(清除自定义)。 */
    fun reminderSoundFlow(): Flow<String> = safeData.map { prefs ->
        prefs[key(KEY_REMINDER_SOUND)]?.takeIf { it.isNotBlank() } ?: DEFAULT_REMINDER_SOUND
    }

    suspend fun setReminderSound(soundId: String) {
        dataStore.edit {
            val id = soundId.trim()
            if (id.isEmpty()) it.remove(key(KEY_REMINDER_SOUND)) else it[key(KEY_REMINDER_SOUND)] = id
        }
    }

    // ── 外观设置(docs/v3-design-alignment-plan.md §3.3 S3/S4)───────────────────

    /** 背景模式,默认 [BackgroundMode.AUTO](自动)。 */
    fun backgroundModeFlow(): Flow<BackgroundMode> =
        safeData.map { prefs -> BackgroundMode.fromRaw(prefs[key(KEY_BACKGROUND_MODE)]) }

    suspend fun setBackgroundMode(mode: BackgroundMode) {
        dataStore.edit { it[key(KEY_BACKGROUND_MODE)] = mode.raw }
    }

    /** 主题色,默认 [ThemeColor.BLUE](蓝)。 */
    fun themeColorFlow(): Flow<ThemeColor> =
        safeData.map { prefs -> ThemeColor.fromRaw(prefs[key(KEY_THEME_COLOR)]) }

    suspend fun setThemeColor(color: ThemeColor) {
        dataStore.edit { it[key(KEY_THEME_COLOR)] = color.raw }
    }

    /** 氛围强度(0..100 的整数),默认 50;越界写入按 0..100 截断。 */
    fun ambienceStrengthFlow(): Flow<Int> = intFlow(KEY_AMBIENCE_STRENGTH, default = 50, range = 0..100)

    suspend fun setAmbienceStrength(strength: Int) = setInt(KEY_AMBIENCE_STRENGTH, strength, range = 0..100)

    /** 首页/附近是否显示地图,默认关(方案:本轮不新建地图数据源)。 */
    fun showMapEnabledFlow(): Flow<Boolean> = boolFlow(KEY_SHOW_MAP_ENABLED, default = false)

    suspend fun setShowMapEnabled(enabled: Boolean) = setBool(KEY_SHOW_MAP_ENABLED, enabled)

    /** 背景是否跟随昼夜变化,默认开。 */
    fun followDayNightEnabledFlow(): Flow<Boolean> = boolFlow(KEY_FOLLOW_DAY_NIGHT_ENABLED, default = true)

    suspend fun setFollowDayNightEnabled(enabled: Boolean) =
        setBool(KEY_FOLLOW_DAY_NIGHT_ENABLED, enabled)

    private fun boolFlow(name: String, default: Boolean): Flow<Boolean> =
        safeData.map { prefs -> prefs[key(name)]?.toBooleanStrictOrNull() ?: default }

    private suspend fun setBool(name: String, value: Boolean) {
        dataStore.edit { it[key(name)] = value.toString() }
    }

    private fun intFlow(name: String, default: Int, range: IntRange): Flow<Int> =
        safeData.map { prefs -> (prefs[key(name)]?.toIntOrNull() ?: default).coerceIn(range) }

    private suspend fun setInt(name: String, value: Int, range: IntRange) {
        dataStore.edit { it[key(name)] = value.coerceIn(range).toString() }
    }

    private companion object {
        const val KEY_ACTIVE_BACKEND = "active_backend"
        const val KEY_PLUGIN_ENABLED = "plugin_enabled"
        const val KEY_CONFIG_PREFIX = "backend_config."
        const val KEY_REFRESH_OVERRIDE = "refresh_interval_override"
        const val KEY_CITY_DIR = "city_directory."
        const val KEY_CITY_DIR_AT = "city_directory_at."

        // 通知设置
        const val KEY_ARRIVAL_ALERTS_ENABLED = "arrival_alerts_enabled"
        const val KEY_OPERATIONAL_ALERTS_ENABLED = "operational_alerts_enabled"
        const val KEY_SERVICE_ALERTS_ENABLED = "service_alerts_enabled"
        const val KEY_ALERT_LEAD_STOPS = "alert_lead_stops"
        const val KEY_ALERT_LEAD_MINUTES = "alert_lead_minutes"
        const val KEY_QUIET_HOURS_ENABLED = "quiet_hours_enabled"
        const val KEY_QUIET_HOURS_START = "quiet_hours_start"
        const val KEY_QUIET_HOURS_END = "quiet_hours_end"
        const val KEY_REMINDER_SOUND = "reminder_sound"

        // 外观设置
        const val KEY_BACKGROUND_MODE = "background_mode"
        const val KEY_THEME_COLOR = "theme_color"
        const val KEY_AMBIENCE_STRENGTH = "ambience_strength"
        const val KEY_SHOW_MAP_ENABLED = "show_map_enabled"
        const val KEY_FOLLOW_DAY_NIGHT_ENABLED = "follow_day_night_enabled"

        val MINUTE_OF_DAY = 0..1439
    }
}
