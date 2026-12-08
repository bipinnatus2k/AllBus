package io.allbus.core.designsystem.semantic

import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import java.time.Instant

/** 是否携带可展示的分类/富内容(severity/cause/effect/url/image/TTS);旧全局公告返回 false。 */
fun Notice.hasNoticeDecorations(): Boolean =
    severity != NoticeSeverity.UNKNOWN ||
        cause != NoticeCause.UNKNOWN ||
        effect != NoticeEffect.UNKNOWN ||
        !url.isNullOrBlank() ||
        !imageUrl.isNullOrBlank() ||
        !ttsTitle.isNullOrBlank() ||
        !ttsBody.isNullOrBlank()

/** 公告是否应出现在当前线路/站点:必须有 scope(全局公告走公告屏),且命中任一维度。 */
fun Notice.matchesScopedLocation(
    agencyId: String? = null,
    routeId: RouteId? = null,
    stopId: StopId? = null,
    directionId: DirectionId? = null,
    tripId: String? = null,
    routeType: Int? = null,
    activeAt: Instant? = null,
): Boolean {
    if (scope.isEmpty) return false
    if (!scope.matches(agencyId, routeId, stopId, directionId, tripId, routeType)) return false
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
