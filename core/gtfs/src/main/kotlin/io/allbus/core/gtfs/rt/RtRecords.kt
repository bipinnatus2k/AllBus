package io.allbus.core.gtfs.rt

/**
 * GTFS-RT 解码产物:**原始记录**(枚举存 wire int,docs/gtfs-native.md §7)。
 * 域映射决策(状态/占用/剔除/投影)只存在于 query 引擎,不在此处。
 * 时间统一为 epoch 毫秒(proto 的秒 × 1000;未提供 → null)。
 */
class RtFeed(
    val headerTimestampMs: Long?,
    val vehicles: List<RtVehicle>,
    val tripUpdates: List<RtTripUpdate>,
    val alerts: List<RtAlert>,
    val unknownEntities: Int,
)

class RtTrip(
    val tripId: String?,
    val routeId: String?,
    val directionId: Int?,
    val scheduleRelationshipRaw: Int?,
)

class RtVehicle(
    val trip: RtTrip?,
    val vehicleId: String?,
    val vehicleLabel: String?,
    val currentStopSeq: Int?,
    val statusRaw: Int?, // 0 INCOMING_AT,1 STOPPED_AT,2 IN_TRANSIT_TO
    val occupancyRaw: Int?, // 0 EMPTY..6 NOT_ACCEPTING,7 NOT_AVAILABLE,8 NO_DATA
    val timestampMs: Long?,
)

class RtStopTime(
    val stopSequence: Int?,
    val stopId: String?,
    val arrivalTimeMs: Long?, // StopTimeEvent.time 绝对时刻
    val departureTimeMs: Long?,
    val arrivalDelaySec: Int?, // StopTimeEvent.delay
    val departureDelaySec: Int?,
    val scheduleRelationshipRaw: Int?, // 0 SCHEDULED,1 SKIPPED,2 NO_DATA,3 UNSCHEDULED
)

class RtTripUpdate(
    val trip: RtTrip?,
    val delaySec: Int?,
    val timestampMs: Long?,
    val stopTimes: List<RtStopTime>,
)

/** GTFS-RT TimeRange(active/communication/impact period);start/end 均可缺省。 */
class RtTimeRange(
    val startMs: Long?,
    val endMs: Long?,
) {
    fun contains(nowMs: Long): Boolean =
        (startMs == null || nowMs >= startMs) && (endMs == null || nowMs <= endMs)
}

/**
 * GTFS-RT EntitySelector:公告作用域的一个合取条件。
 * 枚举/方向存 wire int,域映射只在 query 引擎。
 */
class RtEntitySelector(
    val agencyId: String? = null,
    val routeId: String? = null,
    val routeTypeRaw: Int? = null,
    val trip: RtTrip? = null,
    val stopId: String? = null,
    val directionIdRaw: Int? = null,
)

/**
 * GTFS-RT Alert 原始记录。activeStartMs/activeEndMs 为「首个 active_period」的兼容投影
 * (旧查询/旧测试依赖);完整多时段在 [activePeriods],通讯/影响时段分列保留。
 */
class RtAlert(
    val id: String,
    val title: String?,
    val body: String?,
    val activeStartMs: Long?,
    val activeEndMs: Long?,
    val severityRaw: Int?, // 1 UNKNOWN,2 INFO,3 WARNING,4 SEVERE
    val activePeriods: List<RtTimeRange> = emptyList(),
    val communicationPeriods: List<RtTimeRange> = emptyList(),
    val impactPeriods: List<RtTimeRange> = emptyList(),
    val informedEntities: List<RtEntitySelector> = emptyList(),
    val causeRaw: Int? = null, // 1 UNKNOWN_CAUSE,2 OTHER_CAUSE,3 TECHNICAL_PROBLEM,...
    val effectRaw: Int? = null, // 1 NO_SERVICE,2 REDUCED_SERVICE,3 SIGNIFICANT_DELAYS,...
    val url: String? = null,
    val ttsHeader: String? = null,
    val ttsDescription: String? = null,
    val imageUrl: String? = null,
    val imageAlt: String? = null,
    val causeDetail: String? = null,
    val effectDetail: String? = null,
)
