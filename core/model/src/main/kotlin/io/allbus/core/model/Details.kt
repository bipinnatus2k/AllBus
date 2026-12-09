package io.allbus.core.model

import java.time.Instant
import kotlin.math.ceil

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
) {
    /**
     * headway 归一为「向上取整到分钟」的 (min, max) 区间;单一 headway 归一为 min == max。
     * 缺省/非法(≤0)字段互相回退,两者皆缺 → null(UI 不渲染)。
     */
    fun headwayMinuteRange(): Pair<Int, Int>? {
        val single = headwaySeconds?.takeIf { it > 0 }
        val minSeconds = headwayMinSeconds?.takeIf { it > 0 } ?: single ?: return null
        val maxSeconds = headwayMaxSeconds?.takeIf { it > 0 } ?: single ?: return null
        val min = ceil(minSeconds / 60.0).toInt().coerceAtLeast(1)
        val max = ceil(maxSeconds / 60.0).toInt().coerceAtLeast(1)
        return minOf(min, max) to maxOf(min, max)
    }
}

/** 生效/通信/影响时间窗(GTFS-RT TimeRange)。 */
data class TimeRange(
    val start: Instant? = null,
    val end: Instant? = null,
) {
    fun isActive(at: Instant): Boolean =
        (start == null || !at.isBefore(start)) && (end == null || !at.isAfter(end))
}
