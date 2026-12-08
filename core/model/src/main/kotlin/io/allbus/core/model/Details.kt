package io.allbus.core.model

import java.time.Instant

/*
 * 实时与站点增强字段的公共小类型。
 *
 * 这些字段全部**可选**：后端不提供时保持 null/空集合，UI 隐藏对应区块；
 * 声明了对应 Capability 只表示“有能力提供”，不保证每条数据都带。
 */

/** 路况拥堵程度(GTFS-RT CongestionLevel 的领域化子集)。 */
enum class Congestion {
    LOW,
    MODERATE,
    HEAVY,
    SEVERE,
}

/** 单节车厢的拥挤度(GTFS-RT CarriageDetails)。 */
data class CarriageOccupancy(
    val label: String? = null,
    val occupancyPercent: Int? = null,
)

/** 无障碍状态:未知 / 可用 / 不可用。 */
enum class WheelchairAccessibility {
    UNKNOWN,
    ACCESSIBLE,
    NOT_ACCESSIBLE,
}

/** 站点层级(GTFS location_type 0..4)。 */
enum class StopLocationType {
    STOP,
    STATION,
    ENTRANCE,
    GENERIC_NODE,
    BOARDING_AREA,
}

/**
 * 频率制班次信息(GTFS frequencies.txt / GTFS-RT TripDescriptor.start_time)。
 * [headwaySeconds] 是单一 headway；区间制用 [headwayMinSeconds]/[headwayMaxSeconds]。
 */
data class FrequencyInfo(
    val headwaySeconds: Int? = null,
    val headwayMinSeconds: Int? = null,
    val headwayMaxSeconds: Int? = null,
    val isFrequencyBased: Boolean = true,
)

/** 生效/通信/影响时间窗(GTFS-RT TimeRange)。 */
data class TimeRange(
    val start: Instant? = null,
    val end: Instant? = null,
) {
    fun isActive(at: Instant): Boolean =
        (start == null || !at.isBefore(start)) && (end == null || !at.isAfter(end))
}
