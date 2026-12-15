package io.allbus.core.datastore

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.SettingKind
import io.allbus.core.backend.SettingSpec
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.Capability
import io.allbus.core.model.ThemeColor
import kotlinx.coroutines.flow.first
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
        val settings = SettingsStore(InMemoryPreferencesDataStore())
        assertNull(settings.activeBackendId())
        settings.setActiveBackendId("io.allbus.demo")
        assertEquals("io.allbus.demo", settings.activeBackendId())
    }

    @Test
    fun `plugins are enabled by default and can be disabled`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())
        assertTrue(settings.isPluginEnabled("io.allbus.reference"))

        settings.setPluginEnabled("io.allbus.reference", false)
        assertFalse(settings.isPluginEnabled("io.allbus.reference"))
        assertTrue(settings.isPluginEnabled("io.allbus.demo"))

        settings.setPluginEnabled("io.allbus.reference", true)
        assertTrue(settings.isPluginEnabled("io.allbus.reference"))
    }

    @Test
    fun `backend config splits values and secrets and omits blanks`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())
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
        val settings = SettingsStore(InMemoryPreferencesDataStore())
        assertNull(settings.refreshIntervalOverrideMs())

        settings.setRefreshIntervalOverrideMs(30_000)
        assertEquals(30_000L, settings.refreshIntervalOverrideMs())

        settings.setRefreshIntervalOverrideMs(null)
        assertNull(settings.refreshIntervalOverrideMs())
    }

    // ── 通知设置 ────────────────────────────────────────────────────────────

    @Test
    fun `通知三开关默认值_到站与运营变开_服务通知关`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())

        assertTrue(settings.arrivalAlertsEnabledFlow().first())
        assertTrue(settings.operationalAlertsEnabledFlow().first())
        assertFalse(settings.serviceAlertsEnabledFlow().first())
    }

    @Test
    fun `通知三开关读写往返`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())

        settings.setArrivalAlertsEnabled(false)
        settings.setOperationalAlertsEnabled(false)
        settings.setServiceAlertsEnabled(true)

        assertFalse(settings.arrivalAlertsEnabledFlow().first())
        assertFalse(settings.operationalAlertsEnabledFlow().first())
        assertTrue(settings.serviceAlertsEnabledFlow().first())
    }

    @Test
    fun `提前提醒站数默认2_写入越界按1到20截断`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())
        assertEquals(2, settings.alertLeadStopsFlow().first())

        settings.setAlertLeadStops(5)
        assertEquals(5, settings.alertLeadStopsFlow().first())

        settings.setAlertLeadStops(0)
        assertEquals(1, settings.alertLeadStopsFlow().first())

        settings.setAlertLeadStops(99)
        assertEquals(20, settings.alertLeadStopsFlow().first())
    }

    @Test
    fun `提前提醒分钟数默认1_写入越界按1到60截断`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())
        assertEquals(1, settings.alertLeadMinutesFlow().first())

        settings.setAlertLeadMinutes(5)
        assertEquals(5, settings.alertLeadMinutesFlow().first())

        settings.setAlertLeadMinutes(0)
        assertEquals(1, settings.alertLeadMinutesFlow().first())

        settings.setAlertLeadMinutes(999)
        assertEquals(60, settings.alertLeadMinutesFlow().first())
    }

    @Test
    fun `免打扰时段默认23点到7点且启用`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())

        assertEquals(
            QuietHours(enabled = true, startMinuteOfDay = 23 * 60, endMinuteOfDay = 7 * 60),
            settings.quietHoursFlow().first(),
        )
    }

    @Test
    fun `免打扰时段读写往返_越界分钟截断`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())

        settings.setQuietHours(
            QuietHours(enabled = false, startMinuteOfDay = 22 * 60, endMinuteOfDay = 6 * 60 + 30),
        )
        assertEquals(
            QuietHours(enabled = false, startMinuteOfDay = 22 * 60, endMinuteOfDay = 6 * 60 + 30),
            settings.quietHoursFlow().first(),
        )

        settings.setQuietHours(QuietHours(startMinuteOfDay = -1, endMinuteOfDay = 2000))
        val clamped = settings.quietHoursFlow().first()
        assertEquals(0, clamped.startMinuteOfDay)
        assertEquals(1439, clamped.endMinuteOfDay)
    }

    @Test
    fun `提醒声音默认值_自定义标识往返_空串回退默认`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())
        assertEquals(DEFAULT_REMINDER_SOUND, settings.reminderSoundFlow().first())

        settings.setReminderSound("chime")
        assertEquals("chime", settings.reminderSoundFlow().first())

        settings.setReminderSound("  ")
        assertEquals(DEFAULT_REMINDER_SOUND, settings.reminderSoundFlow().first())
    }

    // ── 外观设置 ────────────────────────────────────────────────────────────

    @Test
    fun `外观设置默认值`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())

        assertEquals(BackgroundMode.AUTO, settings.backgroundModeFlow().first())
        assertEquals(ThemeColor.BLUE, settings.themeColorFlow().first())
        assertEquals(50, settings.ambienceStrengthFlow().first())
        assertFalse(settings.showMapEnabledFlow().first())
        assertTrue(settings.followDayNightEnabledFlow().first())
    }

    @Test
    fun `外观设置读写往返`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())

        settings.setBackgroundMode(BackgroundMode.WEATHER)
        settings.setThemeColor(ThemeColor.PINK)
        settings.setAmbienceStrength(80)
        settings.setShowMapEnabled(true)
        settings.setFollowDayNightEnabled(false)

        assertEquals(BackgroundMode.WEATHER, settings.backgroundModeFlow().first())
        assertEquals(ThemeColor.PINK, settings.themeColorFlow().first())
        assertEquals(80, settings.ambienceStrengthFlow().first())
        assertTrue(settings.showMapEnabledFlow().first())
        assertFalse(settings.followDayNightEnabledFlow().first())
    }

    @Test
    fun `氛围强度越界按0到100截断`() = runTest {
        val settings = SettingsStore(InMemoryPreferencesDataStore())

        settings.setAmbienceStrength(-10)
        assertEquals(0, settings.ambienceStrengthFlow().first())

        settings.setAmbienceStrength(150)
        assertEquals(100, settings.ambienceStrengthFlow().first())
    }
}
