package io.allbus.core.model

import java.time.Instant

/** GTFS-RT Alert.cause 的领域化子集。 */
enum class NoticeCause {
    UNKNOWN,
    OTHER,
    TECHNICAL_PROBLEM,
    STRIKE,
    DEMONSTRATION,
    ACCIDENT,
    HOLIDAY,
    WEATHER,
    MAINTENANCE,
    CONSTRUCTION,
    POLICE_ACTIVITY,
    MEDICAL_EMERGENCY,
}

/** GTFS-RT Alert.effect 的领域化子集。 */
enum class NoticeEffect {
    UNKNOWN,
    NO_SERVICE,
    REDUCED_SERVICE,
    SIGNIFICANT_DELAYS,
    DETOUR,
    ADDITIONAL_SERVICE,
    MODIFIED_SERVICE,
    OTHER,
    STOP_MOVED,
    NO_EFFECT,
    ACCESSIBILITY_ISSUE,
}

enum class NoticeSeverity {
    UNKNOWN,
    INFO,
    WARNING,
    SEVERE,
}

/**
 * 公告作用域(GTFS-RT EntitySelector)。空集合表示不限定；多个维度之间是 AND，
 * 同一维度内是 OR。UI 用 [matches] 判断“这条公告是否属于当前线路/站点”。
 */
data class NoticeScope(
    val agencyIds: Set<String> = emptySet(),
    val routeIds: Set<RouteId> = emptySet(),
    val routeTypes: Set<Int> = emptySet(),
    val directionIds: Set<DirectionId> = emptySet(),
    val tripIds: Set<String> = emptySet(),
    val stopIds: Set<StopId> = emptySet(),
) {
    val isEmpty: Boolean
        get() = agencyIds.isEmpty() && routeIds.isEmpty() && routeTypes.isEmpty() &&
            directionIds.isEmpty() && tripIds.isEmpty() && stopIds.isEmpty()

    fun matches(
        agencyId: String? = null,
        routeId: RouteId? = null,
        stopId: StopId? = null,
        directionId: DirectionId? = null,
        tripId: String? = null,
        routeType: Int? = null,
    ): Boolean =
        (agencyIds.isEmpty() || (agencyId != null && agencyId in agencyIds)) &&
            (routeIds.isEmpty() || (routeId != null && routeId in routeIds)) &&
            (routeTypes.isEmpty() || (routeType != null && routeType in routeTypes)) &&
            (directionIds.isEmpty() || (directionId != null && directionId in directionIds)) &&
            (tripIds.isEmpty() || (tripId != null && tripId in tripIds)) &&
            (stopIds.isEmpty() || (stopId != null && stopId in stopIds))
}

data class Notice(
    val id: String,
    val title: String,
    val body: String,
    val publishedAt: Instant? = null,
    val pinned: Boolean = false,
    val severity: NoticeSeverity = NoticeSeverity.UNKNOWN,
    val cause: NoticeCause = NoticeCause.UNKNOWN,
    val effect: NoticeEffect = NoticeEffect.UNKNOWN,
    val url: String? = null,
    val imageUrl: String? = null,
    val imageAlt: String? = null,
    val ttsTitle: String? = null,
    val ttsBody: String? = null,
    /**
     * 作用域选择器,**元素之间 OR**(GTFS-RT informed_entity 多实体语义:任一实体命中即相关)。
     * 每个元素内部维度之间 AND(同一实体的多字段同时限定)。
     * 空元素 = 不命中(解码端丢弃空实体:wire `scope:{}` 与全空 EntitySelector 均归一为空列表)。
     * 空列表 = 全局公告(旧后端行为,走公告屏)。
     */
    val scopes: List<NoticeScope> = emptyList(),
    val activePeriods: List<TimeRange> = emptyList(),
)

/** 分页结果;nextCursor 为 null 表示末页。 */
data class Page<T>(
    val items: List<T>,
    val nextCursor: Int? = null,
)
