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
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore("allbus_settings")

/**
 * 激活后端/插件启停/每后端配置(docs/architecture.md §11)。
 * 构造器接受 [DataStore],Context 便捷构造器供 Koin 装配;测试可注入文件型 DataStore。
 */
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

    private companion object {
        const val KEY_ACTIVE_BACKEND = "active_backend"
        const val KEY_PLUGIN_ENABLED = "plugin_enabled"
        const val KEY_CONFIG_PREFIX = "backend_config."
        const val KEY_REFRESH_OVERRIDE = "refresh_interval_override"
        const val KEY_CITY_DIR = "city_directory."
        const val KEY_CITY_DIR_AT = "city_directory_at."
    }
}
