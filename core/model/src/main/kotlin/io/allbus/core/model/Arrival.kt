package io.allbus.core.model

import java.time.Instant

/**
 * 到站时间的领域语义(docs/architecture.md §3)。
 * 约定:上游 etaMinutes==0 映射为 [Eta.AtStop](由 codec 负责), [Eta.In] 恒为正数分钟。
 */
sealed interface Eta {
    /** 实时倒计时(整数分钟,恒 ≥ 1)。 */
    data class In(val minutes: Int) : Eta {
        init {
            require(minutes > 0) { "Eta.In 的分钟数必须 > 0(0 用 AtStop 表达)" }
        }
    }

    /** 即将进站/已到站。 */
    data object AtStop : Eta

    /** 时刻表时间。 */
    data class Scheduled(val time: Instant) : Eta

    /** 厂商文案原样显示(如「末班车 22:30」「暂停服务」)。 */
    data class Text(val raw: String) : Eta {
        init {
            require(raw.isNotBlank()) { "Eta.Text 不能为空白" }
        }
    }

    /** 无任何可用信息(推导场景),UI 以「N 站外」表达。 */
    data object Unknown : Eta
}

enum class Occupancy { EMPTY, FEW, MANY, FULL }

data class Arrival(
    val vehicleId: VehicleId? = null,
    val vehicleLabel: String? = null,
    val eta: Eta,
    /** 距该站还有几站;推导场景必有,直取场景可缺省。 */
    val stopsAway: Int? = null,
    val occupancy: Occupancy? = null,
    /** 预测不确定性(±分钟,GTFS-RT StopTimeEvent.uncertainty);null = 未提供。 */
    val uncertaintyMinutes: Int? = null,
    /** 真实车辆牌号(与 vehicleLabel 不同:label 是运营编号,plate 是车牌)。 */
    val vehiclePlate: String? = null,
    /** 车辆无障碍状态;null = 未提供。 */
    val wheelchairAccessible: WheelchairAccessibility? = null,
    /** 拥挤度百分比 0..100(GTFS-RT occupancy_percentage);null = 未提供。 */
    val occupancyPercent: Int? = null,
    /** 路况拥堵(GTFS-RT congestion_level);null = 未提供。 */
    val congestion: Congestion? = null,
    /** 多车厢拥挤度(地铁/多节车辆);空 = 未提供。 */
    val carriages: List<CarriageOccupancy> = emptyList(),
    /** 临时站台/停靠点(GTFS-RT StopTimeProperties.assigned_stop_id / platform_code)。 */
    val platformCode: String? = null,
    /** 该班次终点/方向牌(中途可能变化,来自 stop_headsign / trip_headsign)。 */
    val headsign: String? = null,
    /** 班次短名(如通勤铁路车次号)。 */
    val tripShortName: String? = null,
    /** 相对计划时刻的延误秒数(负 = 提前)。 */
    val delaySeconds: Int? = null,
    /** 频率制班次的 headway 信息;null = 非频率制或未提供。 */
    val frequency: FrequencyInfo? = null,
)

data class RouteArrivals(
    val route: RouteSummary,
    val directionId: DirectionId? = null,
    val arrivals: List<Arrival>,
)

data class StopArrivals(
    val stop: StopSummary,
    val routes: List<RouteArrivals>,
    /** 影响本站的改道/甩站/替换站点;空 = 无或后端未提供。 */
    val modifications: List<TripModification> = emptyList(),
)

/** 按站查询到站的入参(stop_arrivals 能力的查询对象)。 */
data class StopArrivalsQuery(
    val stopId: StopId,
    val routeId: RouteId? = null,
    val limit: Int? = null,
)
