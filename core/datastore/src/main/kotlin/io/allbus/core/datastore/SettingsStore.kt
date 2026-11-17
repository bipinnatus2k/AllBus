package io.allbus.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.SettingKind
import kotlinx.coroutines.flow.Flow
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

    /** 激活后端 id(BackendId.raw)。 */
    suspend fun activeBackendId(): String? =
        dataStore.data.first()[key(KEY_ACTIVE_BACKEND)]

    fun activeBackendIdFlow(): Flow<String?> =
        dataStore.data.map { it[key(KEY_ACTIVE_BACKEND)] }

    suspend fun setActiveBackendId(id: String) {
        dataStore.edit { it[key(KEY_ACTIVE_BACKEND)] = id }
    }

    /** 插件启用状态(未记录 = 启用)。 */
    suspend fun isPluginEnabled(pluginId: String): Boolean =
        dataStore.data.first()[key("$KEY_PLUGIN_ENABLED.$pluginId")] != "false"

    suspend fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        dataStore.edit {
            if (enabled) it.remove(key("$KEY_PLUGIN_ENABLED.$pluginId"))
            else it[key("$KEY_PLUGIN_ENABLED.$pluginId")] = "false"
        }
    }

    /** 每后端配置(values/SECRETS 均为明文 DataStore;Keystore 加密为 hardening 后续项)。 */
    suspend fun backendConfig(manifest: BackendManifest): ProviderConfig {
        val prefs = dataStore.data.first()
        val values = manifest.settings
            .filter { it.kind != SettingKind.SECRET }
            .associate { spec ->
                spec.key to (prefs[key("${KEY_CONFIG_PREFIX}${manifest.id.raw}.${spec.key}")] ?: "")
            }
        val secrets = manifest.settings
            .filter { it.kind == SettingKind.SECRET }
            .associate { spec ->
                spec.key to (prefs[key("${KEY_CONFIG_PREFIX}${manifest.id.raw}.${spec.key}")] ?: "")
            }
        return ProviderConfig(values = values.filterValues { it.isNotEmpty() }, secrets = secrets.filterValues { it.isNotEmpty() })
    }

    suspend fun setBackendValue(backendId: String, key: String, value: String) {
        dataStore.edit { it[key("$KEY_CONFIG_PREFIX$backendId.$key")] = value }
    }

    suspend fun setBackendSecret(backendId: String, key: String, value: String) {
        // SECRET 与普通值同库明文存储(Keystore 加密为后续 hardening);键名区分前缀以便审计
        dataStore.edit { it[key("$KEY_CONFIG_PREFIX$backendId.$key")] = value }
    }

    suspend fun refreshIntervalOverrideMs(): Long? =
        dataStore.data.first()[key(KEY_REFRESH_OVERRIDE)]?.toLongOrNull()

    suspend fun setRefreshIntervalOverrideMs(ms: Long?) {
        dataStore.edit {
            if (ms == null) it.remove(key(KEY_REFRESH_OVERRIDE))
            else it[key(KEY_REFRESH_OVERRIDE)] = ms.toString()
        }
    }

    private companion object {
        const val KEY_ACTIVE_BACKEND = "active_backend"
        const val KEY_PLUGIN_ENABLED = "plugin_enabled"
        const val KEY_CONFIG_PREFIX = "backend_config."
        const val KEY_REFRESH_OVERRIDE = "refresh_interval_override"
    }
}