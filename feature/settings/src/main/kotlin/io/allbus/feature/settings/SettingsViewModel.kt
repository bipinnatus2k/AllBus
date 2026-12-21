package io.allbus.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.alerting.AlertRule
import io.allbus.core.alerting.AlertRuleRepository
import io.allbus.core.alerting.AlightAlert
import io.allbus.core.alerting.AlightAlertRepository
import io.allbus.core.alerting.CommuteTask
import io.allbus.core.alerting.CommuteTaskRepository
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.SettingKind
import io.allbus.core.data.CityDirectory
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.QuietHours
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.Capability
import io.allbus.core.model.ThemeColor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PluginToggle(val id: String, val enabled: Boolean)

sealed interface SettingsEvent {
    data class PluginInstalled(val id: String) : SettingsEvent
    data class PluginInstallFailed(val reason: String) : SettingsEvent
    data object CacheCleared : SettingsEvent
}

/** 仅 Wi-Fi 下载地图开关的本地首选项键(只存值,无地图下载功能;不占用 SettingsStore 既有字段语义)。 */
internal const val KEY_WIFI_ONLY_DOWNLOAD = "wifi_only_download_map"

/**
 * 数据与隐私组状态:缓存大小文案与「仅 Wi-Fi 下载地图」开关。
 * 缓存大小由界面在 IO 线程测量后回填(见 [measureCacheDir]),不在组合期读文件系统。
 */
data class DataPrivacyState(
    val cacheSizeBytes: Long = 0L,
    val wifiOnlyDownloadEnabled: Boolean = false,
)

data class SettingsUiState(
    val backends: List<BackendState> = emptyList(),
    val activeId: String? = null,
    val alertRules: List<AlertRule> = emptyList(),
    val pluginToggles: List<PluginToggle> = emptyList(),
    /** backendId → (SettingSpec.key → 值;SECRET 也在内,UI 负责掩码显示)。 */
    val configs: Map<String, Map<String, String>> = emptyMap(),
    /** backendId → 城市目录(docs/multi-backend.md §6.1);缺省 = 尚未取到。 */
    val cityDirectories: Map<String, CityDirectory> = emptyMap(),
    /** backendId → 「自动」当前会选的 cityId;null/缺省 = 无法自动确定。 */
    val autoCities: Map<String, String> = emptyMap(),
    /** 工单 04:设置页新结构状态(外观 / 通知 / 数据与隐私 / 下车提醒 / 通勤任务)。 */
    val appearance: AppearancePrefs = AppearancePrefs(),
    val notification: NotificationPrefs = NotificationPrefs(),
    val dataPrivacy: DataPrivacyState = DataPrivacyState(),
    val alightAlert: AlightAlert? = null,
    val commuteTask: CommuteTask? = null,
)

private data class SettingsSnapshot(
    val backends: List<BackendState> = emptyList(),
    val activeId: String? = null,
    val pluginToggles: List<PluginToggle> = emptyList(),
    val configs: Map<String, Map<String, String>> = emptyMap(),
    val cityDirectories: Map<String, CityDirectory> = emptyMap(),
    val autoCities: Map<String, String> = emptyMap(),
)

private data class SettingsPrefsSnapshot(
    val appearance: AppearancePrefs,
    val notification: NotificationPrefs,
    val dataPrivacy: DataPrivacyState,
)

private fun notificationPrefsFlow(store: SettingsStore): Flow<NotificationPrefs> {
    val switches = combine(
        store.arrivalAlertsEnabledFlow(),
        store.operationalAlertsEnabledFlow(),
        store.serviceAlertsEnabledFlow(),
        store.alertLeadStopsFlow(),
    ) { arrival, operational, service, leadStops ->
        NotificationSwitches(arrival, operational, service, leadStops)
    }
    val rules = combine(
        store.alertLeadMinutesFlow(),
        store.quietHoursFlow(),
        store.reminderSoundFlow(),
    ) { leadMinutes, quietHours, sound ->
        NotificationRules(leadMinutes, quietHours, sound)
    }
    return combine(switches, rules) { s, r ->
        NotificationPrefs(
            arrivalAlertsEnabled = s.arrival,
            operationalAlertsEnabled = s.operational,
            serviceAlertsEnabled = s.service,
            alertLeadStops = s.leadStops,
            alertLeadMinutes = r.leadMinutes,
            quietHours = r.quietHours,
            reminderSound = r.sound,
        )
    }
}

private data class NotificationSwitches(
    val arrival: Boolean,
    val operational: Boolean,
    val service: Boolean,
    val leadStops: Int,
)

private data class NotificationRules(
    val leadMinutes: Int,
    val quietHours: QuietHours,
    val sound: String,
)

/**
 * 设置 + 后端管理 + 插件启停/配置 + 到站提醒规则(docs/architecture.md §10/§12)。
 *
 * 工单 04 扩展:外观/通知偏好经 [SettingsStore] 流读写(老测试以默认 null 构造器参数
 * 兼容,缺省时偏好流退回默认值);下车提醒与通勤任务只读展示状态行,真屏由工单 13/14 实现。
 */
@Suppress("LongParameterList", "TooManyFunctions") // 设置页聚合多领域依赖;拆分会让 Koin 接线与测试构造更绕
class SettingsViewModel(
    private val client: TransitClient,
    private val alertRules: AlertRuleRepository,
    private val gateway: BackendSettingsGateway,
    private val settingsStore: SettingsStore? = null,
    private val alightAlerts: AlightAlertRepository? = null,
    private val commuteTasks: CommuteTaskRepository? = null,
    private val wifiOnlyDownloadFlow: Flow<Boolean>? = null,
    private val setWifiOnlyDownload: (suspend (Boolean) -> Unit)? = null,
) : ViewModel() {

    private val snapshot = MutableStateFlow(SettingsSnapshot())
    private val event = MutableSharedFlow<SettingsEvent>(extraBufferCapacity = 1)
    private val dataPrivacy = MutableStateFlow(DataPrivacyState())

    val events: SharedFlow<SettingsEvent> = event

    /** 外观设置页状态(背景模式 / 主题色 / 氛围强度 / 显示地图 / 跟随昼夜)。 */
    val appearancePrefs: StateFlow<AppearancePrefs> = (
        settingsStore?.let { store ->
            combine(
                store.backgroundModeFlow(),
                store.themeColorFlow(),
                store.ambienceStrengthFlow(),
                store.showMapEnabledFlow(),
                store.followDayNightEnabledFlow(),
            ) { bg, tc, amb, showMap, follow ->
                AppearancePrefs(
                    backgroundMode = bg,
                    themeColor = tc,
                    ambienceStrength = amb,
                    showMapEnabled = showMap,
                    followDayNightEnabled = follow,
                )
            }
        } ?: flowOf(AppearancePrefs())
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppearancePrefs())

    /** 通知设置页状态(三开关 + 提前量 + 免打扰 + 提醒声音)。 */
    val notificationPrefs: StateFlow<NotificationPrefs> = (
        settingsStore?.let(::notificationPrefsFlow) ?: flowOf(NotificationPrefs())
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationPrefs())

    /** 数据与隐私状态(缓存大小由界面 IO 测量回填;仅 Wi-Fi 开关走本地 store 流或默认关闭)。 */
    val dataPrivacyState: StateFlow<DataPrivacyState> = combine(
        dataPrivacy,
        wifiOnlyDownloadFlow ?: flowOf(false),
    ) { local, wifi -> local.copy(wifiOnlyDownloadEnabled = wifi) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DataPrivacyState())

    /** 最新一条进行中的下车提醒(active() 按 createdAt 倒序,首条即最新);工单 13 摘要口径。 */
    val activeAlightAlert: StateFlow<AlightAlert?> =
        (alightAlerts?.active() ?: flowOf(emptyList()))
            .map { list -> list.firstOrNull() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 首个启用的通勤任务(状态行摘要;工单 14 接真屏后口径不变)。 */
    val firstEnabledCommuteTask: StateFlow<CommuteTask?> =
        (commuteTasks?.enabled() ?: flowOf(emptyList()))
            .map { list -> list.firstOrNull() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val uiState: StateFlow<SettingsUiState> = combine(
        snapshot,
        alertRules.rules(),
        activeAlightAlert,
        firstEnabledCommuteTask,
        combine(appearancePrefs, notificationPrefs, dataPrivacyState) { appearance, notification, privacy ->
            SettingsPrefsSnapshot(appearance, notification, privacy)
        },
    ) { backend, rules, alight, commute, prefs ->
        SettingsUiState(
            backends = backend.backends,
            activeId = backend.activeId,
            alertRules = rules,
            pluginToggles = backend.pluginToggles,
            configs = backend.configs,
            cityDirectories = backend.cityDirectories,
            autoCities = backend.autoCities,
            appearance = prefs.appearance,
            notification = prefs.notification,
            dataPrivacy = prefs.dataPrivacy,
            alightAlert = alight,
            commuteTask = commute,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val states = client.backendStates()
            // 激活标识取主站点:它就是"用户选中的后端 + 其当前城市",与查询路径同源
            val activeId = client.primarySite()?.site?.backendId?.raw
            val toggles = gateway.bundledPluginIds().map { id ->
                PluginToggle(id = id, enabled = gateway.isPluginEnabled(id))
            }
            val actives = states.filterIsInstance<BackendState.Active>()
            val configs = actives.associate { active ->
                val config = gateway.backendConfig(active.manifest)
                active.manifest.id.raw to (config.values + config.secrets + config.configSecrets)
            }
            // 城市目录:只有声明了 CITY_DIRECTORY 的后端会真正打网络(TTL 24h,失败留快照)
            val directories = actives
                .filter { Capability.CITY_DIRECTORY in it.granted }
                .associate { it.manifest.id.raw to gateway.cityDirectory(it.manifest.id.raw) }
            // 「自动」当前会选哪座城(docs §7.2):让用户看得见自动结果,而不是一个黑盒选项
            val autoCities = actives
                .filter { it.manifest.cityParam != null }
                .mapNotNull { active -> gateway.autoCity(active.manifest.id.raw)?.let { active.manifest.id.raw to it } }
                .toMap()
            snapshot.value = SettingsSnapshot(
                backends = states,
                activeId = activeId,
                pluginToggles = toggles,
                configs = configs,
                cityDirectories = directories,
                autoCities = autoCities,
            )
        }
    }

    fun activate(backendId: String) {
        viewModelScope.launch {
            gateway.setActiveBackendId(backendId)
            refresh()
        }
    }

    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        viewModelScope.launch {
            gateway.setPluginEnabled(pluginId, enabled)
            gateway.reloadBackends()
            refresh()
        }
    }

    /** 保存某后端的 SettingSpec 表单;空值不覆盖已存值/默认值。 */
    fun saveConfig(manifest: BackendManifest, values: Map<String, String>) {
        viewModelScope.launch {
            manifest.settings.forEach { spec ->
                // 空值 = 清除已存配置(回退 manifest 默认值)
                gateway.setBackendValue(
                    backendId = manifest.id.raw,
                    key = spec.key,
                    value = values[spec.key].orEmpty(),
                    secret = spec.kind == SettingKind.SECRET || spec.kind == SettingKind.PASSWORD,
                )
            }
            gateway.reloadBackends()
            refresh()
        }
    }

    /** 原生协议族准备失败等场景的手动重试(幂等 reload)。 */
    fun reloadBackends() {
        viewModelScope.launch {
            gateway.reloadBackends()
            refresh()
        }
    }

    /** SAF 安装 zip 插件包;成功后重载后端并刷新列表。 */
    fun installPlugin(uri: Uri) {
        viewModelScope.launch {
            val result = gateway.installPlugin(uri)
            val id = result.getOrNull()
            if (id != null) {
                gateway.reloadBackends()
                refresh()
                event.tryEmit(SettingsEvent.PluginInstalled(id))
            } else {
                event.tryEmit(
                    SettingsEvent.PluginInstallFailed(
                        result.exceptionOrNull()?.message ?: "unknown",
                    ),
                )
            }
        }
    }

    /** 新增提醒规则(站点必填;线路可空 = 该站全部线路;提前分钟数须 > 0)。带主站点归属。 */
    fun addAlertRule(stopId: String, routeId: String?, leadMinutes: Int) {
        if (stopId.isBlank() || leadMinutes <= 0) return
        viewModelScope.launch {
            alertRules.save(
                site = client.primarySite()?.site,
                stopId = stopId.trim(),
                routeId = routeId?.trim()?.takeIf { it.isNotEmpty() },
                leadMinutes = leadMinutes,
            )
        }
    }

    fun setAlertEnabled(rule: AlertRule, enabled: Boolean) {
        viewModelScope.launch { alertRules.setEnabled(rule.id, enabled) }
    }

    fun deleteAlertRule(rule: AlertRule) {
        viewModelScope.launch { alertRules.delete(rule.id) }
    }

    // ── 工单 04:外观设置写入 ──────────────────────────────────────────────────

    suspend fun setBackgroundMode(mode: BackgroundMode) {
        settingsStore?.setBackgroundMode(mode)
    }

    suspend fun setThemeColor(color: ThemeColor) {
        settingsStore?.setThemeColor(color)
    }

    suspend fun setAmbienceStrength(strength: Int) {
        settingsStore?.setAmbienceStrength(strength)
    }

    suspend fun setShowMapEnabled(enabled: Boolean) {
        settingsStore?.setShowMapEnabled(enabled)
    }

    suspend fun setFollowDayNightEnabled(enabled: Boolean) {
        settingsStore?.setFollowDayNightEnabled(enabled)
    }

    // ── 工单 04:通知设置写入 ──────────────────────────────────────────────────

    suspend fun setArrivalAlertsEnabled(enabled: Boolean) {
        settingsStore?.setArrivalAlertsEnabled(enabled)
    }

    suspend fun setOperationalAlertsEnabled(enabled: Boolean) {
        settingsStore?.setOperationalAlertsEnabled(enabled)
    }

    suspend fun setServiceAlertsEnabled(enabled: Boolean) {
        settingsStore?.setServiceAlertsEnabled(enabled)
    }

    suspend fun setAlertLeadStops(stops: Int) {
        settingsStore?.setAlertLeadStops(stops)
    }

    suspend fun setAlertLeadMinutes(minutes: Int) {
        settingsStore?.setAlertLeadMinutes(minutes)
    }

    suspend fun setQuietHours(hours: QuietHours) {
        settingsStore?.setQuietHours(hours)
    }

    suspend fun setReminderSound(soundId: String) {
        settingsStore?.setReminderSound(soundId)
    }

    // ── 工单 04:数据与隐私(仅 Wi-Fi 下载地图只存值;清缓存由界面触发 IO) ───────

    fun setWifiOnlyDownloadEnabled(enabled: Boolean) {
        viewModelScope.launch {
            setWifiOnlyDownload?.invoke(enabled)
            dataPrivacy.update { it.copy(wifiOnlyDownloadEnabled = enabled) }
        }
    }

    /** 界面进入时在 IO 线程测量缓存大小后回填(组合期不读文件系统)。 */
    fun reportCacheSize(bytes: Long) {
        dataPrivacy.update { it.copy(cacheSizeBytes = bytes) }
    }

    /** 点击「清除缓存」:递归删除并刷新大小(失败吞掉,由 [clearCacheDirectory] 内部兜底)。 */
    fun clearCache(cacheDir: File) {
        viewModelScope.launch {
            val remaining = withContext(Dispatchers.IO) { clearCacheDirectory(cacheDir) }
            dataPrivacy.update { it.copy(cacheSizeBytes = remaining) }
            event.tryEmit(SettingsEvent.CacheCleared)
        }
    }
}
