package io.allbus.core.data

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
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
import io.allbus.core.testing.fakeManifest
import java.time.Clock
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 行数据门面:线路详情/参照站/提醒规则/实时到站合并,及站点行的逐线路提醒归属。 */
class TransitRowRepositorySpec {

    @Test
    fun `route row merges detail ref stop and direction filtered arrival`() = runTest {
        val backend = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL, Capability.STOP_ARRIVALS)),
        )
        backend.detailHandler = { TransitOutcome.Ok(detail()) }
        backend.arrivalsHandler = { _, routeId, _ -> TransitOutcome.Ok(arrivals(routeId ?: RouteId("1"))) }
        val rules = FakeAlertRuleDao().apply {
            upsert(AlertRuleEntity(stopId = "s1", routeId = "1", leadMinutes = 3))
        }
        val repo = TransitRowRepository(client(backend), rules)

        repo.routeRow(
            RouteRowRef(
                key = "history:route:1",
                routeId = RouteId("1"),
                routeName = "1路",
                refStopId = StopId("s1"),
                refDirectionId = DirectionId("0"),
            ),
        ).test {
            val row = awaitUntil { !it.loading && it.arrival != null }
            assertEquals("history:route:1", row.key)
            assertEquals("站1", row.refStopName)
            assertEquals("终点A", row.headsign)
            assertEquals(LocalTime.of(6, 0), row.firstBus)
            assertEquals(LocalTime.of(22, 0), row.lastBus)
            assertEquals(2, row.stops.size)
            // 按参照方向 0 过滤:取 9 分钟那班,不取方向 1 的 3 分钟
            assertEquals(Eta.In(9), row.arrival?.eta)
            assertEquals(5, row.arrival?.stopsAway)
            assertTrue(row.hasClock)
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
        val repo = TransitRowRepository(client(backend), rules)

        repo.routeRow(RouteRowRef("history:route:1", RouteId("1"), "1路")).test {
            val row = awaitUntil { !it.loading }
            assertNull(row.refStopName)
            assertNull(row.arrival)
            assertTrue(row.hasClock)
            assertEquals("终点A", row.headsign)
            cancelAndIgnoreRemainingEvents()
        }
        // 无参照站 → 不发起站点到站轮询
        assertEquals(0, backend.arrivalsCalls)
    }

    @Test
    fun `stop row maps routes with per-route clock`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Ok(arrivals(RouteId("1"))) }
        val rules = FakeAlertRuleDao().apply {
            upsert(AlertRuleEntity(stopId = "s1", routeId = "1", leadMinutes = 3))
        }
        val repo = TransitRowRepository(client(backend), rules)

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
