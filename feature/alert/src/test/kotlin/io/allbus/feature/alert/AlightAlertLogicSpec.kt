package io.allbus.feature.alert

import io.allbus.core.alerting.AlightObservation
import io.allbus.core.alerting.AlightTriggerMode
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitError
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 工单 13 纯逻辑:下车站校验、车辆默认选择、剩余提示格式化、创建校验与阈值选项。 */
class AlightAlertLogicSpec {

    private val direction = RouteDirection(
        id = DirectionId("d-1"),
        name = "去程",
        stops = listOf(
            StopOnRoute(StopId("s0"), "科技园总站", 0),
            StopOnRoute(StopId("s1"), "科技园②站", 1),
            StopOnRoute(StopId("s2"), "高新园地铁站", 2),
            StopOnRoute(StopId("s3"), "科苑北站", 3),
            StopOnRoute(StopId("s4"), "深大地铁站", 4),
        ),
    )

    private fun vehicle(id: String, seq: Int, label: String? = null) = BusOnRoute(
        vehicleId = VehicleId(id),
        label = label,
        atStopSeq = seq,
        status = VehicleStatus.MOVING,
    )

    @Test
    fun `下车站只允许上车站之后`() {
        val options = alightStopOptions(direction, StopId("s1"))
        assertEquals(listOf("s2", "s3", "s4"), options.map { it.stopId.raw })
        assertEquals("s2", defaultAlightStop(options)?.stopId?.raw)
        assertTrue(alightStopOptions(direction, StopId("s4")).isEmpty())
        assertTrue(alightStopOptions(direction, StopId("missing")).isEmpty())

        assertTrue(isValidAlightStop(direction, StopId("s1"), StopId("s2")))
        assertTrue(isValidAlightStop(direction, StopId("s0"), StopId("s4")))
        // 上车站本身与其之前的站都不可选
        assertFalse(isValidAlightStop(direction, StopId("s2"), StopId("s2")))
        assertFalse(isValidAlightStop(direction, StopId("s2"), StopId("s1")))
        // 不在方向站点表
        assertFalse(isValidAlightStop(direction, StopId("s1"), StopId("missing")))
        assertFalse(isValidAlightStop(direction, StopId("missing"), StopId("s4")))
        assertNull(defaultAlightStop(emptyList()))
    }

    @Test
    fun `车辆默认选择离上车站最近的一辆`() {
        val vehicles = listOf(
            vehicle("v1", seq = 1),
            vehicle("v2", seq = 4),
            vehicle("v3", seq = 6),
        )
        // seq 4 与上车站 4 完全重合
        assertEquals("v2", nearestAlightVehicle(vehicles, boardingSeq = 4)?.vehicleId?.raw)
        // 与上车站 2 距离相同(1 站)时优先尚未过站的车辆
        val tie = listOf(vehicle("behind", seq = 3), vehicle("ahead", seq = 5))
        assertEquals("behind", nearestAlightVehicle(tie, boardingSeq = 4)?.vehicleId?.raw)
        // 创建上下文指定且存在 → 用它;不存在 → 回退最近
        assertEquals("v3", defaultAlightVehicle(vehicles, boardingSeq = 4, preferredVehicleId = "v3")?.vehicleId?.raw)
        assertEquals("v2", defaultAlightVehicle(vehicles, boardingSeq = 4, preferredVehicleId = "gone")?.vehicleId?.raw)
        assertNull(nearestAlightVehicle(emptyList(), boardingSeq = 4))
        assertNull(defaultAlightVehicle(emptyList(), boardingSeq = 4))
    }

    @Test
    fun `剩余提示格式化为站数与分钟`() {
        // 设计原文「还有 3 站，预计 8 分钟后到站」对应 Both(3, 8)
        assertEquals(
            AlightHint.Both(3, 8),
            alightHint(AlightObservation(vehicleSeen = true, stopsAway = 3, minutes = 8)),
        )
        assertEquals(
            AlightHint.Stops(2),
            alightHint(AlightObservation(vehicleSeen = true, stopsAway = 2, minutes = null)),
        )
        assertEquals(
            AlightHint.Minutes(5),
            alightHint(AlightObservation(vehicleSeen = true, stopsAway = null, minutes = 5)),
        )
        // 到站 / 接近到站
        assertEquals(
            AlightHint.AtStop,
            alightHint(AlightObservation(vehicleSeen = true, stopsAway = 0, minutes = 8)),
        )
        assertEquals(
            AlightHint.AtStop,
            alightHint(AlightObservation(vehicleSeen = true, stopsAway = 3, minutes = 0)),
        )
        // 取不到车 / 本轮取数失败 / 无观测 → 降级等待
        assertEquals(AlightHint.Waiting, alightHint(AlightObservation(vehicleSeen = false)))
        assertEquals(
            AlightHint.Waiting,
            alightHint(AlightObservation(vehicleSeen = true, stopsAway = 3, minutes = 8, error = TransitError.Network())),
        )
        assertEquals(AlightHint.Waiting, alightHint(null))
    }

    @Test
    fun `创建参数缺失时给出禁用原因`() {
        val vehicles = listOf(vehicle("v1", seq = 1))
        val stops = alightStopOptions(direction, StopId("s1"))
        assertEquals(
            AlightCreateBlocker.VEHICLES_LOADING,
            alightCreateBlocker("v1", "s2", vehicles, stops, vehiclesLoading = true),
        )
        assertEquals(
            AlightCreateBlocker.NO_VEHICLES,
            alightCreateBlocker(null, "s2", emptyList(), stops),
        )
        assertEquals(
            AlightCreateBlocker.NO_ALIGHT_STOPS,
            alightCreateBlocker("v1", null, vehicles, emptyList()),
        )
        assertEquals(
            AlightCreateBlocker.NO_VEHICLE_SELECTED,
            alightCreateBlocker(null, "s2", vehicles, stops),
        )
        assertEquals(
            AlightCreateBlocker.NO_VEHICLE_SELECTED,
            alightCreateBlocker("gone", "s2", vehicles, stops),
        )
        assertEquals(
            AlightCreateBlocker.NO_ALIGHT_STOP_SELECTED,
            alightCreateBlocker("v1", null, vehicles, stops),
        )
        assertEquals(
            AlightCreateBlocker.NO_ALIGHT_STOP_SELECTED,
            alightCreateBlocker("v1", "s1", vehicles, stops),
        )
        assertNull(alightCreateBlocker("v1", "s2", vehicles, stops))
    }

    @Test
    fun `取值选项与提醒方式顺序`() {
        assertEquals(listOf(1, 2, 3, 4, 5, 6), AlightStopThresholdOptions)
        assertEquals(listOf(1, 2, 3, 5, 10), AlightMinuteThresholdOptions)
        assertEquals(
            listOf(AlightTriggerMode.STOPS, AlightTriggerMode.TIME, AlightTriggerMode.EITHER),
            AlightTriggerModeOrder,
        )
        assertEquals(R.string.alight_mode_stops, alightTriggerModeLabelRes(AlightTriggerMode.STOPS))
        assertEquals(R.string.alight_mode_time, alightTriggerModeLabelRes(AlightTriggerMode.TIME))
        assertEquals(R.string.alight_mode_either, alightTriggerModeLabelRes(AlightTriggerMode.EITHER))
    }
}
