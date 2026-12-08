package io.allbus.core.model

import java.time.Instant

/**
 * 实时改道/甩站/替换站点的领域投影(GTFS-RT TripModifications 的简化形态)。
 *
 * 一个改动可作用于若干线路/方向/行程；[replacementStops] 按顺序替换
 * [replacedStopIds] 对应的区段。后端不提供时列表为空，UI 不显示改道区块。
 */
data class TripModification(
    val id: String? = null,
    val routeId: RouteId? = null,
    val directionId: DirectionId? = null,
    val tripIds: List<String> = emptyList(),
    val title: String? = null,
    val description: String? = null,
    val replacedStopIds: List<StopId> = emptyList(),
    val replacementStops: List<ReplacementStop> = emptyList(),
    val startsAt: Instant? = null,
    val endsAt: Instant? = null,
)

data class ReplacementStop(
    val stop: StopOnRoute,
    /** 从替换站到下一站的行驶时间(GTFS-RT travel_time_to_stop)。 */
    val travelTimeToStopSeconds: Int? = null,
)
