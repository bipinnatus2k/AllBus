package io.allbus.core.gtfs.rt

/**
 * GTFS-RT 解码产物:**原始记录**(枚举存 wire int,docs/gtfs-native.md §7)。
 * 域映射决策(状态/占用/剔除/投影)只存在于 query 引擎,不在此处。
 * 时间统一为 epoch 毫秒(proto 的秒 × 1000;未提供 → null)。
 * 全部增强字段为 additive:旧 feed 缺省时保持 null/空集合,不改变既有分类与映射。
 */
class RtFeed(
    val headerTimestampMs: Long?,
    val vehicles: List<RtVehicle>,
    val tripUpdates: List<RtTripUpdate>,
    val alerts: List<RtAlert>,
    val unknownEntities: Int,
    /** FeedHeader.gtfs_realtime_version(field 1);未提供 → null。 */
    val headerVersion: String? = null,
    /** FeedHeader.incrementality(field 2):0 FULL_DATASET,1 DIFFERENTIAL。 */
    val incrementalityRaw: Int? = null,
    /** FeedHeader.feed_version(field 4)。 */
    val feedVersion: String? = null,
    /** FeedEntity.is_deleted=1 的实体数(已安全跳过,不参与分类)。 */
    val deletedEntities: Int = 0,
)

class RtTrip(
    val tripId: String?,
    val routeId: String?,
    val directionId: Int?,
    val scheduleRelationshipRaw: Int?,
    /** TripDescriptor.start_time(field 2,HH:MM:SS 或 HH:MM)。 */
    val startTime: String? = null,
    /** TripDescriptor.start_date(field 3,YYYYMMDD)。 */
    val startDate: String? = null,
)

/** TripUpdate.vehicle(field 3)/VehiclePosition.vehicle(field 8):车辆身份与无障碍状态。 */
class RtVehicleDescriptor(
    val vehicleId: String?,
    val vehicleLabel: String?,
    val licensePlate: String?,
    /** VehicleDescriptor.wheelchair_accessible:0 UNKNOWN,1 ACCESSIBLE,2 NOT_ACCESSIBLE。 */
    val wheelchairRaw: Int?,
)

/** VehiclePosition.position(field 2):坐标与运动学(odometer 为 double,其余 float)。 */
class RtPosition(
    val latitude: Float,
    val longitude: Float,
    val bearing: Float?,
    val odometer: Double?,
    val speed: Float?,
)

/** VehiclePosition.multi_carriage_details(field 11):单节车厢拥挤度。 */
class RtCarriage(
    val label: String?,
    /** CarriageDetails.occupancy_percentage(0..100);未提供 → null。 */
    val occupancyPercent: Int?,
)

class RtVehicle(
    val trip: RtTrip?,
    val vehicleId: String?,
    val vehicleLabel: String?,
    val currentStopSeq: Int?,
    val statusRaw: Int?, // 0 INCOMING_AT,1 STOPPED_AT,2 IN_TRANSIT_TO
    val occupancyRaw: Int?, // 0 EMPTY..6 NOT_ACCEPTING,7 NOT_AVAILABLE,8 NO_DATA
    val timestampMs: Long?,
    val licensePlate: String? = null,
    /** VehicleDescriptor.wheelchair_accessible:0 UNKNOWN,1 ACCESSIBLE,2 NOT_ACCESSIBLE。 */
    val wheelchairRaw: Int? = null,
    /** VehiclePosition.stop_id(field 7):无 current_stop_sequence 的 feed 用它投影。 */
    val stopId: String? = null,
    val position: RtPosition? = null,
    /** VehiclePosition.congestion_level(field 6):0 UNKNOWN,1 RUNNING_SMOOTHLY,2 STOP_AND_GO,3 CONGESTION,4 SEVERE。 */
    val congestionRaw: Int? = null,
    /** VehiclePosition.occupancy_percentage(field 10)。 */
    val occupancyPercent: Int? = null,
    val carriages: List<RtCarriage> = emptyList(),
)

class RtStopTime(
    val stopSequence: Int?,
    val stopId: String?,
    val arrivalTimeMs: Long?, // StopTimeEvent.time 绝对时刻
    val departureTimeMs: Long?,
    val arrivalDelaySec: Int?, // StopTimeEvent.delay
    val departureDelaySec: Int?,
    val scheduleRelationshipRaw: Int?, // 0 SCHEDULED,1 SKIPPED,2 NO_DATA,3 UNSCHEDULED
    /** StopTimeEvent.uncertainty(field 3,秒)。 */
    val arrivalUncertaintySec: Int? = null,
    val departureUncertaintySec: Int? = null,
    /** StopTimeEvent.scheduled_time(field 4)。 */
    val scheduledArrivalTimeMs: Long? = null,
    val scheduledDepartureTimeMs: Long? = null,
    /** StopTimeProperties.assigned_stop_id(field 6.1):临时站台/停靠点。 */
    val assignedStopId: String? = null,
    /** StopTimeProperties.stop_headsign(field 6.2)。 */
    val stopHeadsign: String? = null,
    /** StopTimeProperties.pickup_type(field 6.3)。 */
    val pickupTypeRaw: Int? = null,
    /** StopTimeProperties.drop_off_type(field 6.4)。 */
    val dropOffTypeRaw: Int? = null,
    /** StopTimeUpdate.departure_occupancy_status(field 7):OccupancyStatus 枚举原值。 */
    val departureOccupancyRaw: Int? = null,
)

/** TripUpdate.trip_properties(field 6):替代行程的 ID/时刻/headsign/短名。 */
class RtTripProperties(
    val tripId: String? = null,
    val startDate: String? = null,
    val startTime: String? = null,
    val shapeId: String? = null,
    val tripHeadsign: String? = null,
    val tripShortName: String? = null,
)

class RtTripUpdate(
    val trip: RtTrip?,
    val delaySec: Int?,
    val timestampMs: Long?,
    val stopTimes: List<RtStopTime>,
    /** TripUpdate.vehicle(field 3)。 */
    val vehicle: RtVehicleDescriptor? = null,
    /** TripUpdate.trip_properties(field 6)。 */
    val tripProperties: RtTripProperties? = null,
)

class RtAlert(
    val id: String,
    val title: String?,
    val body: String?,
    val activeStartMs: Long?, // 首个 active_period.start
    val activeEndMs: Long?,
    val severityRaw: Int?, // 1 UNKNOWN,2 INFO,3 WARNING,4 SEVERE
)
