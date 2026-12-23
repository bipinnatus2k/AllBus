package io.allbus.feature.alert

import androidx.lifecycle.viewModelScope
import io.allbus.core.alerting.AlightAlertRepository
import io.allbus.core.alerting.AlightAlertStatus
import io.allbus.core.alerting.AlightTriggerMode
import io.allbus.core.backend.BackendId
import io.allbus.core.data.SiteId
import io.allbus.core.data.SiteResolution
import io.allbus.core.database.AlightAlertDao
import io.allbus.core.database.AlightAlertEntity
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.testClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 工单 13 ViewModel:创建流程、配置即时写回与并发字段保护、重新开启重置状态、默认解析。 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlightAlertViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun routeDetail(): RouteDetail = RouteDetail(
        route = RouteSummary(RouteId("r-1"), "B737"),
        directions = listOf(
            RouteDirection(
                id = DirectionId("d-1"),
                name = "去程",
                stops = listOf(
                    StopOnRoute(StopId("s-board"), "科技园总站", 0),
                    StopOnRoute(StopId("s-1"), "科技园②站", 1),
                    StopOnRoute(StopId("s-2"), "高新园地铁站", 2),
                    StopOnRoute(StopId("s-3"), "科苑北站", 3),
                    StopOnRoute(StopId("s-4"), "深大地铁站", 4),
                ),
            ),
        ),
    )

    private fun backend(realtime: List<BusOnRoute> = emptyList()): FakeBackend {
        val fake = FakeBackend(
            fakeManifest(
                id = "fake.alight",
                capabilities = setOf(Capability.ROUTE_DETAIL, Capability.ROUTE_REALTIME),
            ),
        )
        fake.detailHandler = { TransitOutcome.Ok(routeDetail()) }
        fake.realtimeHandler = { routeId, directionId ->
            TransitOutcome.Ok(RouteRealtime(routeId, directionId, realtime))
        }
        return fake
    }

    private fun entity(
        id: Long = 0,
        routeName: String = "B737",
        triggerMode: String = "stops",
        stopThreshold: Int = 2,
        minuteThreshold: Int = 3,
        createdAt: Long = 1_000L,
        lastSeenAt: Long? = null,
        status: String = "active",
    ): AlightAlertEntity = AlightAlertEntity(
        id = id,
        routeId = "r-1",
        routeName = routeName,
        directionId = "d-1",
        vehicleId = "v-1",
        boardingStopId = "s-board",
        boardingStopName = "科技园总站",
        alightStopId = "s-4",
        alightStopName = "深大地铁站",
        triggerMode = triggerMode,
        stopThreshold = stopThreshold,
        minuteThreshold = minuteThreshold,
        vibrate = true,
        showOnLockScreen = true,
        createdAt = createdAt,
        lastSeenAt = lastSeenAt,
        status = status,
        backendId = "fake.alight",
    )

    private suspend fun TestScope.awaitState(
        vm: AlightAlertViewModel,
        predicate: (AlightAlertUiState) -> Boolean,
    ): AlightAlertUiState {
        advanceUntilIdle()
        return withTimeout(5_000) { vm.uiState.first(predicate) }
    }

    @Test
    fun `从线路详情创建下车提醒`() = runTest(dispatcher) {
        val dao = FakeAlightAlertDao()
        val vehicles = listOf(
            BusOnRoute(VehicleId("v-1"), label = "K1", atStopSeq = 1, status = VehicleStatus.MOVING),
            BusOnRoute(VehicleId("v-2"), label = "K2", atStopSeq = 0, status = VehicleStatus.MOVING),
            BusOnRoute(VehicleId("v-3"), label = "K3", atStopSeq = 4, status = VehicleStatus.MOVING),
        )
        val vm = AlightAlertViewModel(
            alerts = AlightAlertRepository(dao),
            transit = testClient(backend(vehicles)),
            args = AlightAlertArgs(
                routeId = RouteId("r-1"),
                directionId = DirectionId("d-1"),
                boardingStopId = StopId("s-board"),
                resolution = SiteResolution.Resolved(SiteId(BackendId("fake.alight"))),
            ),
            nowMs = { 1_700_000_123_000L },
        )
        val created = awaitState(vm) {
            it is AlightAlertUiState.Create && !it.vehiclesLoading
        } as AlightAlertUiState.Create
        assertEquals("B737", created.routeName)
        assertEquals("科技园总站", created.boardingStopName)
        assertEquals(listOf("s-1", "s-2", "s-3", "s-4"), created.alightStops.map { it.stopId.raw })
        // 默认下车站 = 上车站的下一站
        assertEquals("s-1", created.selectedAlightStopId)
        // 默认车辆 = 离上车站(seq 0)最近的一辆(v-2)
        assertEquals("v-2", created.selectedVehicleId)
        assertTrue(created.canCreate)

        // 允许切换车辆/下车站;上车站及其之前的站选择被忽略
        vm.selectVehicle("v-3")
        vm.selectAlightStop("s-4")
        vm.selectAlightStop("s-board")
        val updated = awaitState(vm) {
            it is AlightAlertUiState.Create && it.selectedVehicleId == "v-3"
        } as AlightAlertUiState.Create
        assertEquals("s-4", updated.selectedAlightStopId)
        assertEquals("v-3", updated.selectedVehicleId)

        vm.create()
        advanceUntilIdle()
        val row = dao.rows.single()
        assertEquals("r-1", row.routeId)
        assertEquals("B737", row.routeName)
        assertEquals("d-1", row.directionId)
        assertEquals("v-3", row.vehicleId)
        assertEquals("s-board", row.boardingStopId)
        assertEquals("科技园总站", row.boardingStopName)
        assertEquals("s-4", row.alightStopId)
        assertEquals("深大地铁站", row.alightStopName)
        assertEquals("stops", row.triggerMode)
        assertEquals(2, row.stopThreshold)
        assertEquals(3, row.minuteThreshold)
        assertTrue(row.vibrate)
        assertTrue(row.showOnLockScreen)
        assertEquals(1_700_000_123_000L, row.createdAt)
        assertEquals("active", row.status)
        assertEquals("fake.alight", row.backendId)

        val trip = awaitState(vm) { it is AlightAlertUiState.Trip } as AlightAlertUiState.Trip
        assertEquals(row.id, trip.alert.id)
        assertEquals("v-3", trip.alert.vehicleId)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `无车可跟踪或上车站为终点站时禁用开启`() = runTest(dispatcher) {
        val dao = FakeAlightAlertDao()
        val noVehicleVm = AlightAlertViewModel(
            alerts = AlightAlertRepository(dao),
            transit = testClient(backend(emptyList())),
            args = AlightAlertArgs(routeId = RouteId("r-1"), directionId = DirectionId("d-1"), boardingStopId = StopId("s-board")),
        )
        val noVehicle = awaitState(noVehicleVm) {
            it is AlightAlertUiState.Create && !it.vehiclesLoading
        } as AlightAlertUiState.Create
        assertEquals(AlightCreateBlocker.NO_VEHICLES, noVehicle.blocker)
        assertFalse(noVehicle.canCreate)
        noVehicleVm.create()
        advanceUntilIdle()
        assertTrue(dao.rows.isEmpty())
        noVehicleVm.viewModelScope.cancel()

        val lastStopVm = AlightAlertViewModel(
            alerts = AlightAlertRepository(dao),
            transit = testClient(
                backend(listOf(BusOnRoute(VehicleId("v-1"), atStopSeq = 4, status = VehicleStatus.MOVING))),
            ),
            args = AlightAlertArgs(routeId = RouteId("r-1"), directionId = DirectionId("d-1"), boardingStopId = StopId("s-4")),
        )
        val lastStop = awaitState(lastStopVm) {
            it is AlightAlertUiState.Create && !it.vehiclesLoading
        } as AlightAlertUiState.Create
        assertTrue(lastStop.alightStops.isEmpty())
        assertNull(lastStop.selectedAlightStopId)
        assertEquals(AlightCreateBlocker.NO_ALIGHT_STOPS, lastStop.blocker)
        assertFalse(lastStop.canCreate)
        lastStopVm.create()
        advanceUntilIdle()
        assertTrue(dao.rows.isEmpty())
        lastStopVm.viewModelScope.cancel()
    }

    @Test
    fun `页面修改即时写回且不覆盖服务字段`() = runTest(dispatcher) {
        val dao = FakeAlightAlertDao()
        val id = dao.upsert(entity(status = "active", createdAt = 1_000L, lastSeenAt = null))
        val vm = AlightAlertViewModel(
            alerts = AlightAlertRepository(dao),
            transit = testClient(backend()),
            args = AlightAlertArgs(alertId = id),
            nowMs = { 5_000L },
        )
        val initial = awaitState(vm) { it is AlightAlertUiState.Trip } as AlightAlertUiState.Trip
        assertEquals(id, initial.alert.id)

        // 模拟前台 Service 同时刷新最近看到时刻
        dao.upsert(dao.byId(id)!!.copy(lastSeenAt = 2_000L))

        vm.setMode(id, AlightTriggerMode.EITHER)
        vm.setStopThreshold(id, 4)
        vm.setMinuteThreshold(id, 5)
        vm.setVibrate(id, false)
        vm.setShowOnLockScreen(id, false)
        advanceUntilIdle()

        val saved = dao.byId(id)!!
        assertEquals("either", saved.triggerMode)
        assertEquals(4, saved.stopThreshold)
        assertEquals(5, saved.minuteThreshold)
        assertFalse(saved.vibrate)
        assertFalse(saved.showOnLockScreen)
        // 服务字段保留最新值,不被页面旧快照覆盖
        assertEquals("active", saved.status)
        assertEquals(2_000L, saved.lastSeenAt)
        assertEquals(1_000L, saved.createdAt)

        val trip = awaitState(vm) {
            it is AlightAlertUiState.Trip && it.alert.mode == AlightTriggerMode.EITHER
        } as AlightAlertUiState.Trip
        assertEquals(4, trip.alert.stopThreshold)
        assertEquals(5, trip.alert.minuteThreshold)
        assertFalse(trip.alert.vibrate)
        assertFalse(trip.alert.showOnLockScreen)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `关闭结束_重新开启重置状态_删除`() = runTest(dispatcher) {
        val dao = FakeAlightAlertDao()
        val id = dao.upsert(
            entity(
                triggerMode = "time",
                stopThreshold = 4,
                minuteThreshold = 5,
                createdAt = 1_000L,
                lastSeenAt = 2_000L,
                status = "active",
            ),
        )
        val vm = AlightAlertViewModel(
            alerts = AlightAlertRepository(dao),
            transit = testClient(backend()),
            args = AlightAlertArgs(alertId = id),
            nowMs = { 9_000L },
        )
        awaitState(vm) { it is AlightAlertUiState.Trip }

        vm.setEnabled(id, false)
        advanceUntilIdle()
        // finish 写枚举名(ignoreCase 解析),领域状态为 FINISHED
        assertEquals(AlightAlertStatus.FINISHED, AlightAlertRepository(dao).byId(id)?.status)

        vm.setEnabled(id, true)
        advanceUntilIdle()
        val reopened = dao.byId(id)!!
        assertEquals("active", reopened.status)
        // 重新开启重置为新 ACTIVE:创建时刻刷新、最近看到清空,原提醒方式/阈值保留
        assertEquals(9_000L, reopened.createdAt)
        assertNull(reopened.lastSeenAt)
        assertEquals("time", reopened.triggerMode)
        assertEquals(4, reopened.stopThreshold)
        assertEquals(5, reopened.minuteThreshold)

        vm.delete(id)
        advanceUntilIdle()
        assertTrue(dao.rows.isEmpty())
        assertEquals(AlightAlertUiState.Empty, awaitState(vm) { it is AlightAlertUiState.Empty })
        vm.viewModelScope.cancel()
    }

    @Test
    fun `默认入口优先最新ACTIVE否则最近历史`() = runTest(dispatcher) {
        val dao = FakeAlightAlertDao()
        val emptyVm = AlightAlertViewModel(
            alerts = AlightAlertRepository(dao),
            transit = testClient(backend()),
        )
        assertEquals(AlightAlertUiState.Empty, awaitState(emptyVm) { it is AlightAlertUiState.Empty })
        emptyVm.viewModelScope.cancel()

        // 仅历史 → 最近历史
        dao.upsert(entity(routeName = "旧历史", createdAt = 100L, status = "finished"))
        dao.upsert(entity(routeName = "新历史", createdAt = 150L, status = "triggered"))
        val historyVm = AlightAlertViewModel(
            alerts = AlightAlertRepository(dao),
            transit = testClient(backend()),
        )
        val history = awaitState(historyVm) { it is AlightAlertUiState.Trip } as AlightAlertUiState.Trip
        assertEquals("新历史", history.alert.routeName)
        assertEquals(AlightAlertStatus.TRIGGERED, history.alert.status)
        historyVm.viewModelScope.cancel()

        // 有 ACTIVE → 最新一条 ACTIVE(即使历史更新也不选历史)
        dao.upsert(entity(routeName = "较旧 ACTIVE", createdAt = 200L, status = "active"))
        dao.upsert(entity(routeName = "最新 ACTIVE", createdAt = 250L, status = "active"))
        dao.upsert(entity(routeName = "更新时间的历史", createdAt = 400L, status = "finished"))
        val activeVm = AlightAlertViewModel(
            alerts = AlightAlertRepository(dao),
            transit = testClient(backend()),
        )
        val active = awaitState(activeVm) { it is AlightAlertUiState.Trip } as AlightAlertUiState.Trip
        assertEquals("最新 ACTIVE", active.alert.routeName)
        activeVm.viewModelScope.cancel()
    }

    @Test
    fun `指定 alertId 不存在时为未找到`() = runTest(dispatcher) {
        val vm = AlightAlertViewModel(
            alerts = AlightAlertRepository(FakeAlightAlertDao()),
            transit = testClient(backend()),
            args = AlightAlertArgs(alertId = 999),
        )
        assertEquals(AlightAlertUiState.NotFound, awaitState(vm) { it is AlightAlertUiState.NotFound })
        vm.viewModelScope.cancel()
    }

    @Test
    fun `进行中行程的剩余提示来自控制器观测`() = runTest(dispatcher) {
        val dao = FakeAlightAlertDao()
        val id = dao.upsert(entity(status = "active", createdAt = 1_000L))
        val vehicles = listOf(BusOnRoute(VehicleId("v-1"), atStopSeq = 2, status = VehicleStatus.MOVING))
        val vm = AlightAlertViewModel(
            alerts = AlightAlertRepository(dao),
            transit = testClient(backend(vehicles)),
            args = AlightAlertArgs(alertId = id),
            pollIntervalMs = 100L,
        )
        advanceUntilIdle()
        // 下车站 seq 4、车在 seq 2 → 还有 2 站(按站数方式不取分钟)
        val hint = withTimeout(5_000) { vm.hint.first { it is AlightHint.Stops } }
        assertEquals(AlightHint.Stops(2), hint)
        vm.viewModelScope.cancel()
    }
}

/** 内存版下车提醒 DAO(与 Room 查询同序:createdAt 倒序;id 自增)。 */
private class FakeAlightAlertDao : AlightAlertDao {
    val rows = mutableListOf<AlightAlertEntity>()
    private val state = MutableStateFlow<List<AlightAlertEntity>>(emptyList())
    private var nextId = 1L

    override fun active(): Flow<List<AlightAlertEntity>> =
        state.map { list -> list.filter { it.status.equals("active", ignoreCase = true) }.sortedByDescending { it.createdAt } }

    override fun all(): Flow<List<AlightAlertEntity>> =
        state.map { list -> list.sortedByDescending { it.createdAt } }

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
