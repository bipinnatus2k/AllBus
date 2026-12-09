package io.allbus.core.designsystem.semantic

import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import java.time.Instant

/** 公告是否应出现在当前线路/站点:必须有作用域(全局公告走公告屏),且命中任一实体(元素间 OR)。 */
fun Notice.matchesScopedLocation(
    agencyId: String? = null,
    routeId: RouteId? = null,
    stopId: StopId? = null,
    directionId: DirectionId? = null,
    tripId: String? = null,
    routeType: Int? = null,
    activeAt: Instant? = null,
): Boolean {
    // scopes 元素之间 OR(GTFS-RT informed_entity);空 scope 元素 = 不命中
    // (解码期已丢弃空实体:wire scope:{} 与全空 EntitySelector 均归一为全局公告 scopes=[])
    if (scopes.none { it.matches(agencyId, routeId, stopId, directionId, tripId, routeType) }) {
        return false
    }
    if (activeAt != null && activePeriods.isNotEmpty()) {
        return activePeriods.any { it.isActive(activeAt) }
    }
    return true
}

private fun Notice.severityRank(): Int = when (severity) {
    NoticeSeverity.SEVERE -> 3
    NoticeSeverity.WARNING -> 2
    NoticeSeverity.INFO -> 1
    NoticeSeverity.UNKNOWN -> 0
}

/**
 * 当前线路/站点的场景公告:命中 scope 后按 SEVERE→WARNING→INFO、发布时间倒序、id 升序排列。
 * 空列表 = 无横幅可显示。
 */
fun scopedNotices(
    notices: List<Notice>,
    agencyId: String? = null,
    routeId: RouteId? = null,
    stopId: StopId? = null,
    directionId: DirectionId? = null,
    tripId: String? = null,
    routeType: Int? = null,
    activeAt: Instant? = null,
): List<Notice> =
    notices
        .filter { it.matchesScopedLocation(agencyId, routeId, stopId, directionId, tripId, routeType, activeAt) }
        .sortedWith(
            compareByDescending<Notice> { it.severityRank() }
                .thenByDescending { it.publishedAt ?: Instant.EPOCH }
                .thenBy { it.id },
        )
