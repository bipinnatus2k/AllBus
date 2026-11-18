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
)

data class RouteArrivals(
    val route: RouteSummary,
    val directionId: DirectionId? = null,
    val arrivals: List<Arrival>,
)

data class StopArrivals(
    val stop: StopSummary,
    val routes: List<RouteArrivals>,
)

/** 按站查询到站的入参(stop_arrivals 能力的查询对象)。 */
data class StopArrivalsQuery(
    val stopId: StopId,
    val routeId: RouteId? = null,
    val limit: Int? = null,
)
