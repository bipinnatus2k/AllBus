package io.allbus.core.designsystem.semantic

import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleStatus

/** 某一站的实时视图:正驶向/停靠该站的车辆(按到站先后,最近在前)。 */
data class StopRealtimeView(
    val seq: Int,
    val buses: List<BusOnRoute>,
)

/**
 * 方向实时 × 有序站点表 → 每站实时视图(join 逻辑,纯函数):
 * - 过滤停运车;
 * - 仅保留 `atStopSeq >= seq` 的车(该站之前的车已驶过);
 * - 按剩余站数升序(最近的车在前)。
 */
fun stopRealtimeViews(
    direction: RouteDirection,
    realtime: RouteRealtime?,
): List<StopRealtimeView> {
    if (realtime == null) return direction.stops.map { StopRealtimeView(it.seq, emptyList()) }
    val moving = realtime.vehicles.filter { it.status != VehicleStatus.OFFLINE }
    return direction.stops.map { stop ->
        val buses = moving
            .filter { it.atStopSeq >= stop.seq }
            .sortedBy { it.atStopSeq }
        StopRealtimeView(stop.seq, buses)
    }
}
