package io.allbus.core.model

/**
 * 站点层级与站内导航(GTFS stops.location_type/parent_station + pathways/levels)。
 *
 * [station] 是聚合后的车站/站点；[platforms] 是归属于它的站台；
 * [entrances] 是出入口；[pathways]/[levels] 仅在 feed 提供时非空。
 */
data class StationInfo(
    val station: StopSummary,
    val platforms: List<StopSummary> = emptyList(),
    val entrances: List<StopSummary> = emptyList(),
    val pathways: List<Pathway> = emptyList(),
    val levels: List<StationLevel> = emptyList(),
) {
    val hasPathways: Boolean get() = pathways.isNotEmpty()
    val hasLevels: Boolean get() = levels.isNotEmpty()
}

/** GTFS pathways.pathway_mode。 */
enum class PathwayMode {
    WALKWAY,
    STAIRS,
    MOVING_SIDEWALK,
    ESCALATOR,
    ELEVATOR,
    FARE_GATE,
    EXIT_GATE,
    UNKNOWN,
}

data class Pathway(
    val id: String,
    val fromStopId: StopId,
    val toStopId: StopId,
    val mode: PathwayMode = PathwayMode.UNKNOWN,
    val isBidirectional: Boolean = false,
    val lengthMeters: Double? = null,
    val traversalTimeSeconds: Int? = null,
    val stairCount: Int? = null,
    val maxSlope: Double? = null,
    val minWidth: Double? = null,
    val signpostedAs: String? = null,
    val reversedSignpostedAs: String? = null,
)

data class StationLevel(
    val id: String,
    val index: Double? = null,
    val name: String? = null,
)
