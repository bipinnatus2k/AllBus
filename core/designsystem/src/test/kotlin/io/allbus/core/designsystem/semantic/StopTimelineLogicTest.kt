package io.allbus.core.designsystem.semantic

import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopId
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StopTimelineLogicTest {

    private fun direction() = RouteDirection(
        DirectionId("d1"), "上行",
        stops = (0..5).map { StopOnRoute(StopId("s-00${it + 1}"), "站$it", it) },
    )

    private fun bus(id: String, seq: Int, status: VehicleStatus = VehicleStatus.MOVING, eta: Eta? = null) =
        BusOnRoute(VehicleId(id), label = id, atStopSeq = seq, status = status, eta = eta)

    @Test
    fun `每站过滤已驶过车辆_按剩余站数升序`() {
        val realtime = RouteRealtime(
            RouteId("r-101"), DirectionId("d1"),
            vehicles = listOf(
                bus("v1", 3), bus("v0", 0), bus("v2", 4),
            ),
        )
        val views = stopRealtimeViews(direction(), realtime)
        assertEquals(6, views.size)
        val stop2 = views.first { it.seq == 2 }
        // v0(seq0) 已驶过 2 号站 → 不出现;v1(3) 比 v2(4) 近
        assertEquals(listOf("v1", "v2"), stop2.buses.map { it.vehicleId.raw })
    }

    @Test
    fun `停运车不参与视图`() {
        val realtime = RouteRealtime(
            RouteId("r-101"), DirectionId("d1"),
            vehicles = listOf(bus("v-off", 1, status = VehicleStatus.OFFLINE)),
        )
        val views = stopRealtimeViews(direction(), realtime)
        assertTrue(views.all { it.buses.isEmpty() })
    }

    @Test
    fun `realtime 为 null_全部空视图`() {
        val views = stopRealtimeViews(direction(), null)
        assertEquals(6, views.size)
        assertTrue(views.all { it.buses.isEmpty() })
    }

    @Test
    fun `临近标签_AT_STOP或两分钟内`() {
        assertTrue(busProximityLabel(bus("v", 2, status = VehicleStatus.AT_STOP), seq = 2) == "at_stop")
        assertTrue(busProximityLabel(bus("v", 2, eta = Eta.AtStop), seq = 2) == "at_stop")
        assertTrue(busProximityLabel(bus("v", 3, eta = Eta.In(1)), seq = 3) == "imminent")
        assertEquals(null, busProximityLabel(bus("v", 5), seq = 3))
    }
}
