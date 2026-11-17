package io.allbus.core.alerting

import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopSummary
import io.allbus.core.model.VehicleId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertMachineSpec {

    private fun arrivals(vararg items: Arrival) = StopArrivals(
        stop = StopSummary(io.allbus.core.model.StopId("s-1"), "站"),
        routes = listOf(RouteArrivals(RouteSummary(io.allbus.core.model.RouteId("r-1"), "1路"), null, items.toList())),
    )

    private fun machine(lead: Int = 5, notified: String? = null) = AlertMachine(lead, notified)

    @Test
    fun `无车_继续观测`() {
        assertEquals(AlertDecision.KeepWatching, machine().decide(arrivals(), null))
    }

    @Test
    fun `eta超窗_继续观测`() {
        val snapshot = arrivals(Arrival(vehicleId = VehicleId("v-1"), eta = Eta.In(9)))
        assertEquals(AlertDecision.KeepWatching, machine(lead = 5).decide(snapshot, null))
    }

    @Test
    fun `eta进窗_通知该车辆`() {
        val snapshot = arrivals(Arrival(vehicleId = VehicleId("v-1"), eta = Eta.In(3)))
        val decision = machine(lead = 5).decide(snapshot, null)
        assertTrue(decision is AlertDecision.Notify)
        assertEquals("v-1", (decision as AlertDecision.Notify).vehicleId)
        assertEquals(3, decision.minutes)
    }

    @Test
    fun `已通知车辆保持安静_不重复轰炸`() {
        val snapshot = arrivals(Arrival(vehicleId = VehicleId("v-1"), eta = Eta.In(2)))
        assertEquals(AlertDecision.KeepWatching, machine(lead = 5).decide(snapshot, ruleNotifiedVehicleId = "v-1"))
        // 持久化 armed 同样生效
        assertEquals(AlertDecision.KeepWatching, machine(lead = 5).decide(snapshot, ruleNotifiedVehicleId = "v-1"))
    }

    @Test
    fun `已通知车到站_重置提醒`() {
        val snapshot = arrivals(Arrival(vehicleId = VehicleId("v-1"), eta = Eta.AtStop))
        assertEquals(AlertDecision.Rearm, machine(lead = 5).decide(snapshot, ruleNotifiedVehicleId = "v-1"))
    }

    @Test
    fun `已通知车消失_其他车进窗_通知新车`() {
        val snapshot = arrivals(Arrival(vehicleId = VehicleId("v-2"), eta = Eta.In(4)))
        val decision = machine(lead = 5).decide(snapshot, ruleNotifiedVehicleId = "v-1")
        assertTrue(decision is AlertDecision.Notify)
        assertEquals("v-2", (decision as AlertDecision.Notify).vehicleId)
    }

    @Test
    fun `AtStop且未提醒_立即通知`() {
        val snapshot = arrivals(Arrival(vehicleId = VehicleId("v-1"), eta = Eta.AtStop))
        val decision = machine(lead = 5).decide(snapshot, null)
        assertTrue(decision is AlertDecision.Notify)
    }

    @Test
    fun `无vehicleId的文案行_跳过`() {
        val snapshot = arrivals(Arrival(eta = Eta.Text("末班车 22:30")))
        assertEquals(AlertDecision.KeepWatching, machine(lead = 5).decide(snapshot, null))
    }

    @Test
    fun `无vehicleId的EtaIn_跳过_避免重复通知`() {
        val snapshot = arrivals(Arrival(eta = Eta.In(2)))
        assertEquals(AlertDecision.KeepWatching, machine(lead = 5).decide(snapshot, null))
    }

    @Test
    fun `已通知车消失且无替代_重置提醒`() {
        val snapshot = arrivals(Arrival(vehicleId = VehicleId("v-2"), eta = Eta.In(9)))
        assertEquals(AlertDecision.Rearm, machine(lead = 5).decide(snapshot, ruleNotifiedVehicleId = "v-1"))
    }
}
