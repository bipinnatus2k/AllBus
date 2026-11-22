package io.allbus.core.data

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.database.testing.FakeAlertRuleDao
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import java.time.Clock
import java.time.LocalTime
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 行数据门面:线路行静态/实时两路拆分、站点行的逐线路提醒归属与实时部件。 */
class TransitRowRepositorySpec {

    @Test
    fun `route row static merges detail ref stop and clock`() = runTest {
        val backend = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL, Capability.STOP_ARRIVALS)),
        )
        backend.detailHandler = { TransitOutcome.Ok(detail()) }
        backend.arrivalsHandler = { _, routeId, _ -> TransitOutcome.Ok(arrivals(routeId ?: RouteId("1"))) }
        val rules = FakeAlertRuleDao().apply {
            upsert(AlertRuleEntity(stopId = "s1", routeId = "1", leadMinutes = 3))
        }
        val repo = TransitRowRepository(client(backend), rules, backgroundScope)

        repo.routeRowStatic(
            RouteRowRef(
                key = "history:route:1",
                routeId = RouteId("1"),
                routeName = "1路",
                refStopId = StopId("s1"),
                refDirectionId = DirectionId("0"),
            ),
        ).test {
            val row = awaitUntil { it.headsign != null }
            assertEquals("history:route:1", row.key)
            assertEquals("站1", row.refStopName)
            assertEquals("终点A", row.headsign)
            assertEquals(LocalTime.of(6, 0), row.firstBus)
            assertEquals(LocalTime.of(22, 0), row.lastBus)
            assertEquals(2, row.stops.size)
            assertTrue(row.hasClock)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `route row realtime filters arrival by reference direction`() = runTest {
        val backend = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL, Capability.STOP_ARRIVALS)),
        )
        backend.arrivalsHandler = { _, routeId, _ -> TransitOutcome.Ok(arrivals(routeId ?: RouteId("1"))) }
        val repo = TransitRowRepository(client(backend), FakeAlertRuleDao(), backgroundScope)

        repo.routeRowRealtime(
            RouteRowRef(
                key = "history:route:1",
                routeId = RouteId("1"),
                routeName = "1路",
                refStopId = StopId("s1"),
                refDirectionId = DirectionId("0"),
            ),
        ).test {
            val ready = awaitUntil { it is RowRealtime.Ready && it.arrival != null } as RowRealtime.Ready
            // 按参照方向 0 过滤:取 9 分钟那班,不取方向 1 的 3 分钟
            assertEquals(Eta.In(9), ready.arrival?.eta)
            assertEquals(5, ready.arrival?.stopsAway)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `route row without ref stop keeps route level clock and skips arrivals`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        backend.detailHandler = { TransitOutcome.Ok(detail()) }
        val rules = FakeAlertRuleDao().apply {
            upsert(AlertRuleEntity(stopId = "s0", routeId = "1", leadMinutes = 3))
        }
        val repo = TransitRowRepository(client(backend), rules, backgroundScope)

        val ref = RouteRowRef("history:route:1", RouteId("1"), "1路")
        repo.routeRowStatic(ref).test {
            val row = awaitUntil { it.headsign != null }
            assertNull(row.refStopName)
            assertTrue(row.hasClock)
            assertEquals("终点A", row.headsign)
            cancelAndIgnoreRemainingEvents()
        }
        // 无参照站 → 实时流直接空 Ready,不发起站点到站轮询
        repo.routeRowRealtime(ref).test {
            assertEquals(RowRealtime.Ready(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(0, backend.arrivalsCalls)
    }

    @Test
    fun `stop row realtime yields first route name and arrival`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Ok(arrivals(RouteId("1"))) }
        val repo = TransitRowRepository(client(backend), FakeAlertRuleDao(), backgroundScope)

        repo.stopRowRealtime(StopRowRef("favorite:stop:s1", StopId("s1"), "中心站")).test {
            val ready = awaitUntil { it is RowRealtime.Ready && it.arrival != null } as RowRealtime.Ready
            assertEquals("1路", ready.routeName)
            assertEquals(Eta.In(9), ready.arrival?.eta)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `stop row maps routes with per-route clock`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Ok(arrivals(RouteId("1"))) }
        val rules = FakeAlertRuleDao().apply {
            upsert(AlertRuleEntity(stopId = "s1", routeId = "1", leadMinutes = 3))
        }
        val repo = TransitRowRepository(client(backend), rules, backgroundScope)

        repo.stopRow(StopRowRef("nearby:stop:s1", StopId("s1"), "中心站")).test {
            val row = awaitUntil { !it.loading }
            assertEquals("nearby:stop:s1", row.key)
            assertEquals(StopId("s1"), row.stopId)
            assertEquals(2, row.routes.size)
            val first = row.routes.first { it.routeId == RouteId("1") }
            assertTrue(first.hasClock)
            assertEquals(Eta.In(9), first.arrivals.first().eta)
            assertFalse(row.routes.first { it.routeId == RouteId("2") }.hasClock)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `同语义键双收集者_上游池化去重_display键保持各自`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Ok(arrivals(RouteId("1"))) }
        val rules = FakeAlertRuleDao()
        val repo = TransitRowRepository(client(backend), rules, backgroundScope)

        val job = launch {
            repo.stopRow(StopRowRef("nearby:stop:s1", StopId("s1"), "中心站")).collect { }
        }
        runCurrent()
        assertEquals(1, backend.arrivalsCalls)

        // 不同面板的 display key、同一语义站点:接上池,不重拉
        repo.stopRow(StopRowRef("favorite:stop:s1", StopId("s1"), "中心站")).test {
            val row = awaitUntil { !it.loading }
            assertEquals("favorite:stop:s1", row.key)
            assertEquals(Eta.In(9), row.routes.first().arrivals.first().eta)
            assertEquals(1, backend.arrivalsCalls)
            cancelAndIgnoreRemainingEvents()
        }
        job.cancel()
    }

    @Test
    fun `滚出宽限期内重挂_续流零网络不重拉`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Ok(arrivals(RouteId("1"))) }
        val repo = TransitRowRepository(client(backend), FakeAlertRuleDao(), backgroundScope)

        val ref = StopRowRef("nearby:stop:s1", StopId("s1"), "中心站")
        val job = launch { repo.stopRow(ref).collect { } }
        runCurrent() // 首拉完成
        job.cancel()
        runCurrent() // 不推进虚拟时间:仍在 stopTimeout 宽限内

        repo.stopRow(StopRowRef("favorite:stop:s1", StopId("s1"), "中心站")).test {
            val row = awaitItem()
            assertFalse(row.loading) // 直接续上在跑的上游,不发新拉取
            assertEquals("favorite:stop:s1", row.key)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(1, backend.arrivalsCalls)
    }

    @Test
    fun `滚出超时重挂_TTL内先发缓存快照再静默更新`() = runTest {
        val clock = FakeClock()
        var seq = 0
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Ok(arrivalsWithEta(++seq)) }
        val repo = TransitRowRepository(client(backend), FakeAlertRuleDao(), backgroundScope, clock)

        val ref = StopRowRef("nearby:stop:s1", StopId("s1"), "中心站")
        val job = launch { repo.stopRow(ref).collect { } }
        runCurrent() // 首拉完成:eta 1 分钟
        job.cancel()
        runCurrent()
        advanceTimeBy(3_000.milliseconds) // 超过 stopTimeout,上游停轮询
        clock.advance(5_000) // < 保留 TTL,缓存仍新鲜

        repo.stopRow(ref).test {
            val warm = awaitItem()
            assertFalse(warm.loading) // 不回骨架:缓存快照打底
            assertEquals(Eta.In(1), warm.routes.single().arrivals.single().eta)
            val fresh = awaitItem()
            assertEquals(Eta.In(2), fresh.routes.single().arrivals.single().eta) // 后台静默更新到位
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `TTL过期重挂_回Loading重拉不冒充新鲜`() = runTest {
        val clock = FakeClock()
        var seq = 0
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Ok(arrivalsWithEta(++seq)) }
        val repo = TransitRowRepository(client(backend), FakeAlertRuleDao(), backgroundScope, clock)

        val ref = StopRowRef("nearby:stop:s1", StopId("s1"), "中心站")
        val job = launch { repo.stopRow(ref).collect { } }
        runCurrent()
        job.cancel()
        runCurrent()
        advanceTimeBy(3_000.milliseconds)
        clock.advance(61_000) // 超过保留 TTL

        repo.stopRow(ref).test {
            assertTrue((awaitItem()).loading) // 过期数据不冒充新鲜:诚实回加载态
            assertEquals(Eta.In(2), (awaitItem()).routes.single().arrivals.single().eta)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `线路行重挂_TTL内不发loading快照_静态信息立即可见`() = runTest {
        val clock = FakeClock()
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        backend.detailHandler = { TransitOutcome.Ok(detail()) }
        val repo = TransitRowRepository(client(backend), FakeAlertRuleDao(), backgroundScope, clock)

        val ref = RouteRowRef("history:route:1", RouteId("1"), "1路")
        val job = launch { repo.routeRowStatic(ref).collect { } }
        runCurrent()
        job.cancel()
        runCurrent()
        advanceTimeBy(3_000.milliseconds)
        clock.advance(5_000)

        repo.routeRowStatic(ref).test {
            val first = awaitItem()
            assertEquals("终点A", first.headsign)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `提醒规则单飞共享_多行只挂一个DAO订阅`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Ok(arrivals(RouteId("1"))) }
        val dao = CountingRuleDao()
        val repo = TransitRowRepository(client(backend), dao, backgroundScope)

        val j1 = launch { repo.stopRow(StopRowRef("a", StopId("s1"), "中心站")).collect { } }
        val j2 = launch { repo.stopRow(StopRowRef("b", StopId("s2"), "北站")).collect { } }
        runCurrent()
        assertEquals(1, dao.subscriptions)
        j1.cancel()
        j2.cancel()
    }

    private class CountingRuleDao : AlertRuleDao {
        private val delegate = FakeAlertRuleDao()
        var subscriptions = 0

        override fun enabledRules(): Flow<List<AlertRuleEntity>> = delegate.enabledRules()

        override fun all(): Flow<List<AlertRuleEntity>> = delegate.all().onStart { subscriptions++ }

        override suspend fun byId(id: Long): AlertRuleEntity? = delegate.byId(id)

        override suspend fun upsert(rule: AlertRuleEntity): Long = delegate.upsert(rule)

        override suspend fun delete(rule: AlertRuleEntity) = delegate.delete(rule)
    }

    private fun arrivalsWithEta(minutes: Int): StopArrivals = StopArrivals(
        stop = StopSummary(StopId("s1"), "中心站"),
        routes = listOf(
            RouteArrivals(
                route = RouteSummary(RouteId("1"), "1路"),
                directionId = DirectionId("0"),
                arrivals = listOf(Arrival(eta = Eta.In(minutes), stopsAway = 5)),
            ),
        ),
    )

    private fun detail(): RouteDetail = RouteDetail(
        route = RouteSummary(RouteId("1"), "1路"),
        directions = listOf(
            RouteDirection(
                id = DirectionId("0"),
                name = "去程",
                headsign = "终点A",
                firstBus = LocalTime.of(6, 0),
                lastBus = LocalTime.of(22, 0),
                stops = listOf(
                    StopOnRoute(StopId("s0"), "站0", 0),
                    StopOnRoute(StopId("s1"), "站1", 1),
                ),
            ),
            RouteDirection(
                id = DirectionId("1"),
                name = "回程",
                headsign = "终点B",
                stops = listOf(
                    StopOnRoute(StopId("s2"), "站2", 0),
                    StopOnRoute(StopId("s3"), "站3", 1),
                ),
            ),
        ),
    )

    private fun arrivals(routeId: RouteId): StopArrivals = StopArrivals(
        stop = StopSummary(StopId("s1"), "中心站"),
        routes = listOf(
            RouteArrivals(
                route = RouteSummary(routeId, "1路"),
                directionId = DirectionId("0"),
                arrivals = listOf(Arrival(eta = Eta.In(9), stopsAway = 5)),
            ),
            RouteArrivals(
                route = RouteSummary(RouteId("2"), "2路"),
                directionId = DirectionId("1"),
                arrivals = listOf(Arrival(eta = Eta.In(3), stopsAway = 2)),
            ),
        ),
    )

    private fun client(backend: FakeBackend): TransitClient {
        val clock = Clock.systemUTC()
        val poller = PollEngine(clock)
        val cache = RouteDetailCache(clock)
        val orchestrator = RealtimeOrchestrator(CapabilityResolver(cache), poller, clock)
        return TransitClient(
            registry = BackendRegistry(listOf(backend)),
            orchestrator = orchestrator,
            detailCache = cache,
            poller = poller,
            selector = BackendSelector { null },
            clock = clock,
        )
    }

    private suspend fun <T> ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }
}
