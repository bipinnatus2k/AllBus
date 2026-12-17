package io.allbus.core.alerting

import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlightAlertControllerSpec {

    private val clock = FakeClock()
    private val routeId = RouteId("r-1")
    private val directionId = DirectionId("d-1")
    private val alightStopId = StopId("s-alight")

    private fun client(backend: FakeBackend): TransitClient {
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock)
        return TransitClient(
            registry = BackendRegistry(listOf(backend)),
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), poller, clock),
            detailCache = detailCache,
            poller = poller,
            clock = clock,
        )
    }

    private fun backend(): FakeBackend = FakeBackend(
        fakeManifest(
            id = "fake.alight",
            capabilities = setOf(Capability.ROUTE_DETAIL, Capability.ROUTE_REALTIME, Capability.STOP_ARRIVALS),
        ),
    )

    /** 线路 0..4 站,下车站 seq = 4。 */
    private fun stubRoute(backend: FakeBackend) {
        backend.detailHandler = {
            TransitOutcome.Ok(
                RouteDetail(
                    route = RouteSummary(routeId, "B737"),
                    directions = listOf(
                        RouteDirection(
                            id = directionId,
                            name = "去程",
                            stops = listOf(
                                StopOnRoute(StopId("s-board"), "科技园总站", 0),
                                StopOnRoute(StopId("s-1"), "站 1", 1),
                                StopOnRoute(StopId("s-2"), "站 2", 2),
                                StopOnRoute(StopId("s-3"), "站 3", 3),
                                StopOnRoute(alightStopId, "深大地铁站", 4),
                            ),
                        ),
                    ),
                ),
            )
        }
    }

    private fun alert(mode: AlightTriggerMode = AlightTriggerMode.STOPS) = AlightAlert(
        id = 1,
        routeId = routeId.raw,
        routeName = "B737",
        directionId = directionId.raw,
        vehicleId = "v-1",
        boardingStopId = "s-board",
        boardingStopName = "科技园总站",
        alightStopId = alightStopId.raw,
        alightStopName = "深大地铁站",
        mode = mode,
        stopThreshold = 2,
        minuteThreshold = 3,
        createdAtMs = clock.nowMs,
    )

    private fun vehicles(atStopSeq: Int) = RouteRealtime(
        routeId = routeId,
        directionId = directionId,
        vehicles = listOf(
            BusOnRoute(vehicleId = VehicleId("v-1"), atStopSeq = atStopSeq, status = VehicleStatus.MOVING),
        ),
    )

    @Test
    fun `站数来自线路实时的车辆位置`() = runTest {
        val backend = backend()
        stubRoute(backend)
        backend.realtimeHandler = { _, _ -> TransitOutcome.Ok(vehicles(atStopSeq = 2)) }

        val observation = AlightAlertController(client(backend), clock).observe(alert())

        assertTrue(observation.vehicleSeen)
        assertEquals(2, observation.stopsAway)
    }

    @Test
    fun `车辆已过下车站_站数为负`() = runTest {
        val backend = backend()
        stubRoute(backend)
        backend.realtimeHandler = { _, _ -> TransitOutcome.Ok(vehicles(atStopSeq = 5)) }

        val observation = AlightAlertController(client(backend), clock).observe(alert())

        assertTrue(observation.vehicleSeen)
        assertEquals(-1, observation.stopsAway)
    }

    @Test
    fun `车辆不在实时里_视为没看到`() = runTest {
        val backend = backend()
        stubRoute(backend)
        backend.realtimeHandler = { _, _ ->
            TransitOutcome.Ok(RouteRealtime(routeId, directionId, vehicles = emptyList()))
        }

        val observation = AlightAlertController(client(backend), clock).observe(alert())

        assertFalse(observation.vehicleSeen)
    }

    @Test
    fun `按时间_预计分钟来自下车站到站`() = runTest {
        val backend = backend()
        stubRoute(backend)
        backend.realtimeHandler = { _, _ -> TransitOutcome.Ok(vehicles(atStopSeq = 2)) }
        backend.arrivalsHandler = { _, _, _ ->
            TransitOutcome.Ok(
                StopArrivals(
                    stop = StopSummary(alightStopId, "深大地铁站"),
                    routes = listOf(
                        RouteArrivals(
                            route = RouteSummary(routeId, "B737"),
                            directionId = directionId,
                            arrivals = listOf(Arrival(vehicleId = VehicleId("v-1"), eta = Eta.In(3))),
                        ),
                    ),
                ),
            )
        }

        val observation = AlightAlertController(client(backend), clock)
            .observe(alert(mode = AlightTriggerMode.TIME))

        assertTrue(observation.vehicleSeen)
        assertEquals(2, observation.stopsAway)
        assertEquals(3, observation.minutes)
    }

    @Test
    fun `按站数不取到站_不额外请求`() = runTest {
        val backend = backend()
        stubRoute(backend)
        backend.realtimeHandler = { _, _ -> TransitOutcome.Ok(vehicles(atStopSeq = 2)) }

        AlightAlertController(client(backend), clock).observe(alert(mode = AlightTriggerMode.STOPS))

        assertEquals(0, backend.arrivalsCalls)
    }

    @Test
    fun `线路静态取数失败_返回错误而不是按没看到计时`() = runTest {
        val backend = backend()
        stubRoute(backend)
        backend.detailHandler = { TransitOutcome.Err(io.allbus.core.model.TransitError.Network()) }

        val observation = AlightAlertController(client(backend), clock).observe(alert())

        assertFalse(observation.vehicleSeen)
        assertTrue("取数失败要带 error,Service 本轮才不会推进消失计时", observation.error != null)
    }

    @Test
    fun `下车站不在方向站点表_返回错误`() = runTest {
        val backend = backend()
        stubRoute(backend)

        val observation = AlightAlertController(client(backend), clock)
            .observe(alert().copy(alightStopId = "s-not-on-route"))

        assertFalse(observation.vehicleSeen)
        assertTrue(observation.error != null)
    }
}
