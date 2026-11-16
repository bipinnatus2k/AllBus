package io.allbus.core.model

import java.time.LocalTime

data class RouteSummary(
    val id: RouteId,
    val name: String,
    val longName: String? = null,
)

/**
 * 线路详情。**不变量:一次返回全部方向**(方向归一化不变量,docs/architecture.md §3)——
 * 上游是合并传输、逐方向传输还是上/下行分立线路,由适配器吸收,调用方只见到完整 directions。
 */
data class RouteDetail(
    val route: RouteSummary,
    val directions: List<RouteDirection>,
) {
    init {
        require(directions.isNotEmpty()) { "RouteDetail 至少要有一个方向" }
    }

    fun direction(id: DirectionId): RouteDirection? = directions.firstOrNull { it.id == id }
}

data class RouteDirection(
    val id: DirectionId,
    val name: String,
    val headsign: String? = null,
    val firstBus: LocalTime? = null,
    val lastBus: LocalTime? = null,
    val fare: String? = null,
    /** 严格行程顺序;seq == 下标(校验见 init)。 */
    val stops: List<StopOnRoute>,
) {
    init {
        require(stops.isNotEmpty()) { "方向 $id 的站点表不能为空" }
        require(stops.indices.all { stops[it].seq == it }) {
            "方向 $id 的 stops 的 seq 必须严格等于下标 0..n-1"
        }
    }

    fun stop(seq: Int): StopOnRoute? = stops.getOrNull(seq)

    fun stop(id: StopId): StopOnRoute? = stops.firstOrNull { it.stopId == id }
}

data class StopOnRoute(
    val stopId: StopId,
    val name: String,
    val seq: Int,
    val position: GeoPoint? = null,
)

data class StopSummary(
    val id: StopId,
    val name: String,
    val position: GeoPoint? = null,
    val routeIds: List<RouteId> = emptyList(),
)
