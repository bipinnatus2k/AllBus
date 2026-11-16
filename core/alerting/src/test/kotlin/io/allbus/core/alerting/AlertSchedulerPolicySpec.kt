package io.allbus.core.alerting

import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopSummary
import io.allbus.core.model.VehicleId
import org.junit.Assert.assertEquals
import org.junit.Test

class AlertSchedulerPolicySpec {

    private fun arrivals(vararg etas: Eta) = StopArrivals(
        stop = StopSummary(io.allbus.core.model.StopId("s-1"), "站"),
        routes = listOf(
            RouteArrivals(
                RouteSummary(io.allbus.core.model.RouteId("r-1"), "1路"), null,
                etas.mapIndexed { i, eta -> Arrival(vehicleId = VehicleId("v-$i"), eta = eta) },
            ),
        ),
    )

    @Test
    fun `无快照_粗轮询`() {
        assertEquals(PollMode.IDLE_SLOW, AlertSchedulerPolicy.modeFor(null))
    }

    @Test
    fun `快照无eta_粗轮询`() {
        assertEquals(
            PollMode.IDLE_SLOW,
            AlertSchedulerPolicy.modeFor(arrivals(Eta.Text("末班车 22:30"))),
        )
    }

    @Test
    fun `最近eta超窗_粗轮询_进窗_细轮询`() {
        assertEquals(PollMode.IDLE_SLOW, AlertSchedulerPolicy.modeFor(arrivals(Eta.In(30))))
        assertEquals(PollMode.APPROACH_FAST, AlertSchedulerPolicy.modeFor(arrivals(Eta.In(14))))
        assertEquals(PollMode.APPROACH_FAST, AlertSchedulerPolicy.modeFor(arrivals(Eta.In(30), Eta.AtStop)))
    }
}
