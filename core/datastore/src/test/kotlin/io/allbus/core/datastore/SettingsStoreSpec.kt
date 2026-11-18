package io.allbus.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.SettingKind
import io.allbus.core.backend.SettingSpec
import io.allbus.core.model.Capability
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SettingsStore 读写语义(JVM)。
 * 用内存版 [DataStore] 替身隔离文件 I/O(datastore 的 Android FileStorage 只能在设备上跑);
 * 真实落盘由 manual-e2e-checklist.md 的设备项覆盖。
 */
class SettingsStoreSpec {

    @Test
    fun `active backend defaults to null then round-trips`() = runTest {
        val settings = SettingsStore(FakePreferencesDataStore())
        assertNull(settings.activeBackendId())
        settings.setActiveBackendId("io.allbus.demo")
        assertEquals("io.allbus.demo", settings.activeBackendId())
    }

    @Test
    fun `plugins are enabled by default and can be disabled`() = runTest {
        val settings = SettingsStore(FakePreferencesDataStore())
        assertTrue(settings.isPluginEnabled("io.allbus.reference"))

        settings.setPluginEnabled("io.allbus.reference", false)
        assertFalse(settings.isPluginEnabled("io.allbus.reference"))
        assertTrue(settings.isPluginEnabled("io.allbus.demo"))

        settings.setPluginEnabled("io.allbus.reference", true)
        assertTrue(settings.isPluginEnabled("io.allbus.reference"))
    }

    @Test
    fun `backend config splits values and secrets and omits blanks`() = runTest {
        val settings = SettingsStore(FakePreferencesDataStore())
        val manifest = BackendManifest(
            id = BackendId("io.allbus.reference"),
            name = "Reference",
            version = "1.0.0",
            protocol = "allbus.transit/1",
            engine = EngineKind.QUICKJS,
            capabilities = setOf(Capability.ROUTE_CATALOG),
            settings = listOf(
                SettingSpec("baseUrl", "API 地址", SettingKind.ENDPOINT),
                SettingSpec("user", "用户名", SettingKind.TEXT),
                SettingSpec("token", "令牌", SettingKind.SECRET),
                SettingSpec("password", "密码", SettingKind.PASSWORD),
            ),
        )
        assertTrue(settings.backendConfig(manifest).values.isEmpty())

        settings.setBackendValue("io.allbus.reference", "baseUrl", "http://10.0.2.2:8080")
        settings.setBackendSecret("io.allbus.reference", "token", "s3cret")
        settings.setBackendSecret("io.allbus.reference", "password", "pw")

        val config = settings.backendConfig(manifest)
        assertEquals("http://10.0.2.2:8080", config.values["baseUrl"])
        assertEquals(setOf("baseUrl"), config.values.keys)
        assertEquals("s3cret", config.secrets["token"])
        assertEquals(setOf("token"), config.secrets.keys)
        assertEquals("pw", config.configSecrets["password"])

        // 空值 = 清除(回退 manifest 默认值)
        settings.setBackendValue("io.allbus.reference", "baseUrl", "")
        assertNull(settings.backendConfig(manifest).values["baseUrl"])
    }

    @Test
    fun `refresh interval override parses long and clears`() = runTest {
        val settings = SettingsStore(FakePreferencesDataStore())
        assertNull(settings.refreshIntervalOverrideMs())

        settings.setRefreshIntervalOverrideMs(30_000)
        assertEquals(30_000L, settings.refreshIntervalOverrideMs())

        settings.setRefreshIntervalOverrideMs(null)
        assertNull(settings.refreshIntervalOverrideMs())
    }
}

/** 纯 JVM DataStore 替身;edit/updateData 语义与生产实现一致。 */
private class FakePreferencesDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow<Preferences>(emptyPreferences())

    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}
