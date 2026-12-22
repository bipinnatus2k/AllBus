package io.allbus.feature.settings

import androidx.lifecycle.viewModelScope
import io.allbus.core.alerting.AlightAlert
import io.allbus.core.alerting.AlightAlertRepository
import io.allbus.core.alerting.AlightAlertStatus
import io.allbus.core.alerting.AlightTriggerMode
import io.allbus.core.alerting.CommuteRepeat
import io.allbus.core.alerting.CommuteTask
import io.allbus.core.alerting.CommuteTaskRepository
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.data.CityDirectory
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.database.AlightAlertDao
import io.allbus.core.database.AlightAlertEntity
import io.allbus.core.database.CommuteTaskDao
import io.allbus.core.database.CommuteTaskEntity
import io.allbus.core.datastore.InMemoryPreferencesDataStore
import io.allbus.core.datastore.QuietHours
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.Capability
import io.allbus.core.model.ThemeColor
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.testClient
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 工单 04 纯逻辑:提前提醒联动 / 通知计数 / 免打扰格式化 / 通勤摘要 / 缓存大小与清理。 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsLogicSpec {

    @Test
    fun `lead stops row disabled when arrival alerts off`() {
        assertTrue(leadStopsRowEnabled(arrivalAlertsEnabled = true))
        assertFalse(leadStopsRowEnabled(arrivalAlertsEnabled = false))
    }

    @Test
    fun `enabled notification count`() {
        assertEquals(2, enabledNotificationCount(NotificationPrefs()))
        assertEquals(3, enabledNotificationCount(NotificationPrefs(serviceAlertsEnabled = true)))
        assertEquals(
            0,
            enabledNotificationCount(
                NotificationPrefs(arrivalAlertsEnabled = false, operationalAlertsEnabled = false),
            ),
        )
    }

    @Test
    fun `quiet hours formatting`() {
        assertEquals("23:00", formatMinuteOfDay(23 * 60))
        assertEquals("07:00", formatMinuteOfDay(7 * 60))
        assertEquals("00:00", formatMinuteOfDay(0))
        assertEquals("23:59", formatMinuteOfDay(1439))
        assertEquals("23:00 – 07:00", formatQuietHoursRange(QuietHours()))
        assertEquals(
            "22:30 – 06:15",
            formatQuietHoursRange(
                QuietHours(enabled = false, startMinuteOfDay = 22 * 60 + 30, endMinuteOfDay = 6 * 60 + 15),
            ),
        )
    }

    @Test
    fun `alight summary follows mode and active status`() {
        val active = AlightAlert(
            id = 1,
            routeId = "r1",
            routeName = "B737",
            directionId = "d1",
            vehicleId = "v1",
            boardingStopId = "s1",
            boardingStopName = "科技园总站",
            alightStopId = "s2",
            alightStopName = "深大地铁站",
            mode = AlightTriggerMode.STOPS,
            stopThreshold = 2,
            minuteThreshold = 3,
            status = AlightAlertStatus.ACTIVE,
        )
        assertEquals(
            AlightAlertSummary(AlightTriggerMode.STOPS, 2, 3),
            alightAlertSummary(active),
        )
        assertEquals(
            AlightAlertSummary(AlightTriggerMode.TIME, 2, 5),
            alightAlertSummary(active.copy(mode = AlightTriggerMode.TIME, minuteThreshold = 5)),
        )
        assertEquals(
            AlightAlertSummary(AlightTriggerMode.EITHER, 4, 5),
            alightAlertSummary(
                active.copy(mode = AlightTriggerMode.EITHER, stopThreshold = 4, minuteThreshold = 5),
            ),
        )
        // 非 ACTIVE(已提醒/已结束)或无记录 → 不展示摘要(界面走「未开启」)
        assertNull(alightAlertSummary(null))
        assertNull(alightAlertSummary(active.copy(status = AlightAlertStatus.TRIGGERED)))
        assertNull(alightAlertSummary(active.copy(status = AlightAlertStatus.FINISHED)))
    }

    @Test
    fun `commute summary`() {
        val task = CommuteTask(
            stopId = "s1",
            stopName = "科技园②站",
            routes = emptyList(),
            hour = 8,
            minute = 0,
            repeat = CommuteRepeat.WEEKDAYS,
        )
        assertEquals(CommuteSummary("08:00", CommuteRepeat.WEEKDAYS), commuteSummary(task))
        assertEquals(
            CommuteSummary("07:30", CommuteRepeat.DAILY),
            commuteSummary(task.copy(hour = 7, minute = 30, repeat = CommuteRepeat.DAILY)),
        )
        assertNull(commuteSummary(null))
        assertNull(commuteSummary(task.copy(enabled = false)))
    }

    @Test
    fun `cache size formatting`() {
        assertEquals("0 B", formatCacheSize(0))
        assertEquals("512 B", formatCacheSize(512))
        assertEquals("1 KB", formatCacheSize(1_000))
        assertEquals("128 MB", formatCacheSize(128_000_000))
        assertEquals("128.5 MB", formatCacheSize(128_500_000))
        assertEquals("1.5 GB", formatCacheSize(1_500_000_000))
        assertEquals("0 B", formatCacheSize(-1))
    }

    @Test
    fun `directory size and clear`() {
        val dir = Files.createTempDirectory("settings-cache").toFile()
        try {
            File(dir, "a.txt").writeBytes(ByteArray(100))
            File(dir, "sub").mkdir()
            File(dir, "sub/b.bin").writeBytes(ByteArray(50))
            assertEquals(150L, directorySizeBytes(dir))
            assertEquals(0L, clearCacheDirectory(dir))
            assertEquals(0L, directorySizeBytes(dir))
        } finally {
            dir.deleteRecursively()
        }
    }
}

/** 工单 04 VM:外观/通知偏好经 SettingsStore 读写,下车/通勤状态行只读。 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsPrefsSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(
        store: SettingsStore,
        alight: AlightAlertRepository? = null,
        commute: CommuteTaskRepository? = null,
    ): SettingsViewModel {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        return SettingsViewModel(
            client = testClient(fake),
            alertRules = io.allbus.core.alerting.AlertRuleRepository(FakeAlertRuleDao2()),
            gateway = FakeSettingsGateway2(),
            settingsStore = store,
            alightAlerts = alight,
            commuteTasks = commute,
        )
    }

    @Test
    fun `appearance prefs round trip`() = runTest(dispatcher) {
        val store = SettingsStore(InMemoryPreferencesDataStore())
        val vm = vm(store)
        advanceUntilIdle()

        // 默认值:自动 / 蓝 / 50 / 关地图 / 跟随昼夜开。
        // WhileSubscribed StateFlow 未订阅时停留在初始值,故经 first(订阅)读当前值。
        var prefs = vm.appearancePrefs.first()
        assertEquals(BackgroundMode.AUTO, prefs.backgroundMode)
        assertEquals(ThemeColor.BLUE, prefs.themeColor)
        assertEquals(50, prefs.ambienceStrength)
        assertFalse(prefs.showMapEnabled)
        assertTrue(prefs.followDayNightEnabled)

        vm.setBackgroundMode(BackgroundMode.WEATHER)
        vm.setThemeColor(ThemeColor.PINK)
        vm.setAmbienceStrength(80)
        vm.setShowMapEnabled(true)
        vm.setFollowDayNightEnabled(false)
        advanceUntilIdle()

        prefs = vm.appearancePrefs.first()
        assertEquals(BackgroundMode.WEATHER, prefs.backgroundMode)
        assertEquals(ThemeColor.PINK, prefs.themeColor)
        assertEquals(80, prefs.ambienceStrength)
        assertTrue(prefs.showMapEnabled)
        assertFalse(prefs.followDayNightEnabled)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `notification prefs round trip and lead minutes entry`() = runTest(dispatcher) {
        val store = SettingsStore(InMemoryPreferencesDataStore())
        val vm = vm(store)
        advanceUntilIdle()

        var prefs = vm.notificationPrefs.first()
        assertTrue(prefs.arrivalAlertsEnabled)
        assertTrue(prefs.operationalAlertsEnabled)
        assertFalse(prefs.serviceAlertsEnabled)
        assertEquals(2, prefs.alertLeadStops)
        assertEquals(1, prefs.alertLeadMinutes)

        vm.setArrivalAlertsEnabled(false)
        vm.setServiceAlertsEnabled(true)
        vm.setAlertLeadStops(5)
        vm.setAlertLeadMinutes(3)
        vm.setQuietHours(QuietHours(enabled = false, startMinuteOfDay = 22 * 60, endMinuteOfDay = 6 * 60))
        vm.setReminderSound("default")
        advanceUntilIdle()

        prefs = vm.notificationPrefs.first()
        assertFalse(prefs.arrivalAlertsEnabled)
        assertTrue(prefs.serviceAlertsEnabled)
        assertEquals(5, prefs.alertLeadStops)
        assertEquals(3, prefs.alertLeadMinutes)
        assertEquals(QuietHours(enabled = false, startMinuteOfDay = 22 * 60, endMinuteOfDay = 6 * 60), prefs.quietHours)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `alight and commute read models update`() = runTest(dispatcher) {
        val store = SettingsStore(InMemoryPreferencesDataStore())
        val alightDao = FakeAlightAlertDao()
        val commuteDao = FakeCommuteTaskDao()
        val vm = vm(store, AlightAlertRepository(alightDao), CommuteTaskRepository(commuteDao))
        advanceUntilIdle()
        assertNull(vm.activeAlightAlert.first())
        assertNull(vm.firstEnabledCommuteTask.first())

        alightDao.upsert(
            AlightAlertEntity(
                routeId = "r1", routeName = "B737", directionId = "d1", vehicleId = "v1",
                boardingStopId = "s1", boardingStopName = "科技园总站",
                alightStopId = "s2", alightStopName = "深大地铁站",
                triggerMode = "stops", stopThreshold = 2, minuteThreshold = 3,
                createdAt = 1L, status = "active",
            ),
        )
        commuteDao.upsert(
            CommuteTaskEntity(
                stopId = "s1",
                stopName = "科技园②站",
                routes = "[]",
                hour = 8,
                minute = 0,
                repeatMode = "weekdays",
                enabled = true,
            ),
        )
        advanceUntilIdle()

        assertEquals(2, vm.activeAlightAlert.first()?.stopThreshold)
        assertEquals(8, vm.firstEnabledCommuteTask.first()?.hour)
        assertEquals(CommuteSummary("08:00", CommuteRepeat.WEEKDAYS), commuteSummary(vm.firstEnabledCommuteTask.first()))
        vm.viewModelScope.cancel()
    }

    @Test
    fun `missing store falls back to defaults`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val vm = SettingsViewModel(
            client = testClient(fake),
            alertRules = io.allbus.core.alerting.AlertRuleRepository(FakeAlertRuleDao2()),
            gateway = FakeSettingsGateway2(),
        )
        advanceUntilIdle()
        assertEquals(BackgroundMode.AUTO, vm.appearancePrefs.value.backgroundMode)
        assertEquals(2, vm.notificationPrefs.value.alertLeadStops)
        vm.viewModelScope.cancel()
    }
}

/** 与 SettingsViewModelSpec 同实现(本文件独立可读,不跨文件引用私有类);类名加后缀避免同包重声明。 */
private class FakeSettingsGateway2 : BackendSettingsGateway {
    var active: String? = null
    private val enabled = mutableMapOf<String, Boolean>()
    val values = mutableMapOf<Pair<String, String>, String>()
    var reloads = 0

    override suspend fun activeBackendId(): String? = active

    override suspend fun setActiveBackendId(id: String) {
        active = id
    }

    override suspend fun isPluginEnabled(pluginId: String): Boolean = enabled[pluginId] ?: true

    override suspend fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        this.enabled[pluginId] = enabled
    }

    override suspend fun backendConfig(manifest: BackendManifest): ProviderConfig = ProviderConfig()

    override suspend fun setBackendValue(backendId: String, key: String, value: String, secret: Boolean) {
        values[backendId to key] = value
    }

    var directories: Map<String, CityDirectory> = emptyMap()

    override suspend fun cityDirectory(backendId: String): CityDirectory =
        directories[backendId] ?: CityDirectory.NotApplicable

    var autoCities: Map<String, String> = emptyMap()

    override suspend fun autoCity(backendId: String): String? = autoCities[backendId]

    override suspend fun reloadBackends() {
        reloads++
    }

    override suspend fun bundledPluginIds(): List<String> = listOf("io.allbus.demo")

    override suspend fun installPlugin(uri: android.net.Uri): Result<String> =
        Result.success("io.allbus.installed")
}

private class FakeAlertRuleDao2 : AlertRuleDao {
    val rules = mutableListOf<AlertRuleEntity>()
    private val state = MutableStateFlow<List<AlertRuleEntity>>(emptyList())
    private var nextId = 1L

    override fun enabledRules(): Flow<List<AlertRuleEntity>> = state.map { list -> list.filter { it.enabled } }

    override fun all(): Flow<List<AlertRuleEntity>> = state

    override suspend fun byId(id: Long): AlertRuleEntity? = rules.firstOrNull { it.id == id }

    override suspend fun upsert(rule: AlertRuleEntity): Long {
        val id = if (rule.id == 0L) nextId++ else rule.id
        val stored = rule.copy(id = id)
        rules.removeAll { it.id == id }
        rules += stored
        state.value = rules.toList()
        return id
    }

    override suspend fun delete(rule: AlertRuleEntity) {
        rules.removeAll { it.id == rule.id }
        state.value = rules.toList()
    }
}

private class FakeAlightAlertDao : AlightAlertDao {
    private val rows = mutableListOf<AlightAlertEntity>()
    private val state = MutableStateFlow<List<AlightAlertEntity>>(emptyList())
    private var nextId = 1L

    override fun active(): Flow<List<AlightAlertEntity>> =
        state.map { list -> list.filter { it.status.equals("active", ignoreCase = true) } }

    override fun all(): Flow<List<AlightAlertEntity>> = state

    override suspend fun byId(id: Long): AlightAlertEntity? = rows.firstOrNull { it.id == id }

    override suspend fun upsert(alert: AlightAlertEntity): Long {
        val id = if (alert.id == 0L) nextId++ else alert.id
        val stored = alert.copy(id = id)
        rows.removeAll { it.id == id }
        rows += stored
        state.value = rows.toList()
        return id
    }

    override suspend fun delete(alert: AlightAlertEntity) {
        rows.removeAll { it.id == alert.id }
        state.value = rows.toList()
    }
}

private class FakeCommuteTaskDao : CommuteTaskDao {
    private val rows = mutableListOf<CommuteTaskEntity>()
    private val state = MutableStateFlow<List<CommuteTaskEntity>>(emptyList())
    private var nextId = 1L

    override fun enabledTasks(): Flow<List<CommuteTaskEntity>> =
        state.map { list -> list.filter { it.enabled } }

    override fun all(): Flow<List<CommuteTaskEntity>> = state

    override suspend fun byId(id: Long): CommuteTaskEntity? = rows.firstOrNull { it.id == id }

    override suspend fun upsert(task: CommuteTaskEntity): Long {
        val id = if (task.id == 0L) nextId++ else task.id
        val stored = task.copy(id = id)
        rows.removeAll { it.id == id }
        rows += stored
        state.value = rows.toList()
        return id
    }

    override suspend fun delete(task: CommuteTaskEntity) {
        rows.removeAll { it.id == task.id }
        state.value = rows.toList()
    }
}
