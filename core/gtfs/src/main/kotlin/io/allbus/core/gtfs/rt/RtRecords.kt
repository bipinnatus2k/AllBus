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
    /** FeedEntity.trip_modifications(field 8);null/空 = 未提供。 */
    val tripModifications: List<RtTripModifications> = emptyList(),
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

/** TripModifications.SelectedTrips(field 1):一组被改动的行程 + 可选 shape。 */
class RtSelectedTrips(
    val tripIds: List<String>,
    val shapeId: String?,
)

/** TripModifications.Modification.StopSelector:按站序或 stop_id 选择区段端点。 */
class RtStopSelector(
    val stopSequence: Int? = null,
    val stopId: String? = null,
)

/** TripModifications.Modification.ReplacementStop:替换站与到下一站的行驶时间(秒)。 */
class RtReplacementStop(
    val travelTimeToStopSec: Int? = null,
    val stopId: String? = null,
)

/** TripModifications.Modification(field 4):一段甩站/改道及其替换站点。 */
class RtModification(
    val startStopSelector: RtStopSelector?,
    val endStopSelector: RtStopSelector?,
    /** int32,负值表示提前。 */
    val propagatedModificationDelaySec: Int?,
    val replacementStops: List<RtReplacementStop>,
    val serviceAlertId: String?,
    /** epoch 毫秒(proto 秒 × 1000)。 */
    val lastModifiedTimeMs: Long?,
)

/**
 * GTFS-RT FeedEntity.trip_modifications(field 8):
 * selected_trips/start_times/service_dates 描述作用实例,modifications 描述具体改动。
 */
class RtTripModifications(
    val selectedTrips: List<RtSelectedTrips>,
    val startTimes: List<String>,
    val serviceDates: List<String>,
    val modifications: List<RtModification>,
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
