package io.allbus.feature.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.settingsExtraDataStore: DataStore<Preferences> by preferencesDataStore("allbus_settings_extra")

/**
 * 「仅 Wi-Fi 下载地图」开关存储(工单 04):本轮无地图下载功能,只存值。
 * 独立 DataStore 文件,避免改动 [io.allbus.core.datastore.SettingsStore] 既有字段语义;
 * 读失败降级为关闭,不让设置页崩溃。
 */
class WifiOnlyDownloadStore(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.settingsExtraDataStore)

    fun enabledFlow(): Flow<Boolean> = dataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { it[KEY] == true }

    suspend fun setEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY] = enabled }
    }

    private companion object {
        val KEY = androidx.datastore.preferences.core.booleanPreferencesKey(KEY_WIFI_ONLY_DOWNLOAD)
    }
}
