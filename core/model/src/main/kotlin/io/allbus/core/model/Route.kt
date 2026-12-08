package io.allbus.core.model

import java.time.LocalTime

/** 线路模式(GTFS route_type 的领域化子集);未知/扩展值保留 [RouteSummary.routeTypeCode]。 */
enum class RouteMode {
    TRAM,
    SUBWAY,
    RAIL,
    BUS,
    FERRY,
    CABLE_TRAM,
    AERIAL_LIFT,
    FUNICULAR,
    TROLLEYBUS,
    MONORAIL,
    OTHER,
}

data class RouteSummary(
    val id: RouteId,
    val name: String,
    val longName: String? = null,
    /** GTFS route_type 原值;null = 未提供。 */
    val routeTypeCode: Int? = null,
    val mode: RouteMode? = null,
    /** 线路配色(6 位十六进制,不含 #);null = 未提供。 */
    val color: String? = null,
    val textColor: String? = null,
    val agencyId: String? = null,
    val agencyName: String? = null,
    val sortOrder: Int? = null,
    val description: String? = null,
)

/**
 * 线路详情。**不变量:一次返回全部方向**(方向归一化不变量,docs/architecture.md §3)——
 * 上游是合并传输、逐方向传输还是上/下行分立线路,由适配器吸收,调用方只见到完整 directions。
 */
data class RouteDetail(
    val route: RouteSummary,
    val directions: List<RouteDirection>,
    /** 当前生效的改道/甩站/替换站点;空 = 无或后端未提供。 */
    val modifications: List<TripModification> = emptyList(),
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
    /** 结构化票价摘要(GTFS Fares v1/v2);null = 未提供。与 [fare] 文案并存,兼容旧后端。 */
    val fareInfo: FareInfo? = null,
    /** 频率制班次信息;null = 非频率制或未提供。 */
    val frequency: FrequencyInfo? = null,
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
    val parentStationId: StopId? = null,
    val platformCode: String? = null,
    val stopCode: String? = null,
    val locationType: StopLocationType = StopLocationType.STOP,
    val wheelchairBoarding: WheelchairAccessibility = WheelchairAccessibility.UNKNOWN,
)

data class StopSummary(
    val id: StopId,
    val name: String,
    val position: GeoPoint? = null,
    val routeIds: List<RouteId> = emptyList(),
    /** 所属车站(GTFS parent_station);null = 无层级/未提供。 */
    val parentStationId: StopId? = null,
    val locationType: StopLocationType = StopLocationType.STOP,
    val platformCode: String? = null,
    /** 面向乘客的站牌编号(GTFS stop_code)。 */
    val stopCode: String? = null,
    val description: String? = null,
    val url: String? = null,
    val ttsName: String? = null,
    val wheelchairBoarding: WheelchairAccessibility = WheelchairAccessibility.UNKNOWN,
    val levelId: String? = null,
    val zoneId: String? = null,
)
