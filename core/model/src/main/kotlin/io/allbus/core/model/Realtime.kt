package io.allbus.core.model

/**
 * 线路某方向的实时分布:哪辆车在/开往哪个站。
 * 车辆按 [BusOnRoute.atStopSeq] 与 [RouteDirection.stops] 的 seq join 出每站角标。
 */
enum class VehicleStatus { MOVING, AT_STOP, OFFLINE }

data class BusOnRoute(
    val vehicleId: VehicleId,
    val label: String? = null,
    /** 该车正驶向/停靠的站点 seq(以所属方向站点表为基准)。 */
    val atStopSeq: Int,
    val status: VehicleStatus,
    val occupancy: Occupancy? = null,
    /** 上游若有该车的 eta 则携带;推导 arrivals 时透传,无则 Unknown。 */
    val eta: Eta? = null,
    /** 实时车辆坐标(GTFS-RT VehiclePosition.position);null = 未提供。 */
    val position: GeoPoint? = null,
    val bearing: Float? = null,
    val speedMps: Float? = null,
    /** 当前站/下一站 stop_id;供没有 current_stop_sequence 的 feed 做投影。 */
    val stopId: StopId? = null,
    val congestion: Congestion? = null,
    val occupancyPercent: Int? = null,
    val licensePlate: String? = null,
    val wheelchairAccessible: WheelchairAccessibility? = null,
    val carriages: List<CarriageOccupancy> = emptyList(),
) {
    init {
        require(atStopSeq >= 0) { "atStopSeq 不能为负" }
    }
}

data class RouteRealtime(
    val routeId: RouteId,
    val directionId: DirectionId,
    val vehicles: List<BusOnRoute>,
    /** 当前生效的改道/甩站/替换站点(GTFS-RT TripModifications);空 = 无或后端未提供。 */
    val modifications: List<TripModification> = emptyList(),
)
