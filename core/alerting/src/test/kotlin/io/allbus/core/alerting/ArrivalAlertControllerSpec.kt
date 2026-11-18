package io.allbus.core.alerting

import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrivalAlertControllerSpec {

    private val clock = FakeClock()

    private fun controller(backend: FakeBackend): ArrivalAlertController {
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock)
        val client = TransitClient(
            registry = BackendRegistry(listOf(backend)),
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), poller, clock),
            detailCache = detailCache,
            poller = poller,
            clock = clock,
        )
        return ArrivalAlertController(client)
    }

    private fun backend(): FakeBackend =
        FakeBackend(fakeManifest(id = "fake.alert", capabilities = setOf(Capability.STOP_ARRIVALS)))

    private fun rule(lead: Int = 5) = AlertRuleEntity(
        id = 1,
        stopId = "s-1",
        routeId = null,
        leadMinutes = lead,
        enabled = true,
    )

    private fun snapshot(vararg arrivals: Arrival, vehicleRouteId: String = "r-1") = StopArrivals(
        stop = StopSummary(StopId("s-1"), "测试站"),
        routes = listOf(
            RouteArrivals(RouteSummary(RouteId(vehicleRouteId), "1路"), null, arrivals.toList()),
        ),
    )

    @Test
    fun `首帧Loading被跳过_直接得到Ready的Notify决策`() = runTest {
        val backend = backend()
        backend.arrivalsHandler = { _, _, _ ->
            TransitOutcome.Ok(snapshot(Arrival(vehicleId = VehicleId("v-1"), eta = Eta.In(3))))
        }

        // 修复前:.first() 消费 PollEngine 的 Loading,返回 KeepWatching(提醒永不触发)
        val observation = controller(backend).observe(rule(), armedVehicleId = null).first()

        assertEquals(AlertDecision.Notify(vehicleId = "v-1", minutes = 3), observation.decision)
        assertEquals("测试站", observation.snapshot?.stop?.name)
    }

    @Test
    fun `Empty是终态观测_不误发提醒`() = runTest {
        val backend = backend()
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Err(TransitError.Empty) }

        val observation = controller(backend).observe(rule(), armedVehicleId = null).first()

        assertEquals(AlertDecision.KeepWatching, observation.decision)
        assertNull(observation.snapshot)
    }

    @Test
    fun `错误是终态观测_不基于旧数据通知`() = runTest {
        val backend = backend()
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Err(TransitError.Network()) }

        val observation = controller(backend).observe(rule(), armedVehicleId = null).first()

        assertTrue(observation.decision is AlertDecision.KeepWatching)
        assertNull(observation.snapshot)
    }
}
