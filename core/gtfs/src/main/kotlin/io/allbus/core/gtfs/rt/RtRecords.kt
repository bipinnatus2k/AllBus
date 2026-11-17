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
    val statusRaw: Int?,       // 0 INCOMING_AT,1 STOPPED_AT,2 IN_TRANSIT_TO
    val occupancyRaw: Int?,    // 0 EMPTY..6 NOT_ACCEPTING,7 NOT_AVAILABLE,8 NO_DATA
    val timestampMs: Long?,
)

class RtStopTime(
    val stopSequence: Int?,
    val stopId: String?,
    val arrivalTimeMs: Long?,     // StopTimeEvent.time 绝对时刻
    val departureTimeMs: Long?,
    val arrivalDelaySec: Int?,    // StopTimeEvent.delay
    val departureDelaySec: Int?,
    val scheduleRelationshipRaw: Int?, // 0 SCHEDULED,1 SKIPPED,2 NO_DATA,3 UNSCHEDULED
)

class RtTripUpdate(
    val trip: RtTrip?,
    val delaySec: Int?,
    val timestampMs: Long?,
    val stopTimes: List<RtStopTime>,
)

class RtAlert(
    val id: String,
    val title: String?,
    val body: String?,
    val activeStartMs: Long?,   // 首个 active_period.start
    val activeEndMs: Long?,
    val severityRaw: Int?,      // 1 UNKNOWN,2 INFO,3 WARNING,4 SEVERE
)
