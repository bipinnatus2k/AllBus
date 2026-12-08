package io.allbus.core.designsystem.semantic

import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TimeRange
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 场景化公告的纯语义(横幅过滤/排序;不依赖 Compose)。 */
class NoticeSemanticsSpec {

    private val now = Instant.parse("2026-11-10T09:00:00Z")

    private fun notice(
        id: String,
        scope: NoticeScope,
        severity: NoticeSeverity = NoticeSeverity.UNKNOWN,
        publishedAt: Instant? = now,
        activePeriods: List<TimeRange> = emptyList(),
    ) = Notice(
        id = id,
        title = id,
        body = "",
        publishedAt = publishedAt,
        severity = severity,
        scope = scope,
        activePeriods = activePeriods,
    )

    @Test
    fun `全局公告不进入场景横幅_即使有分类`() {
        val global = notice("global", NoticeScope(), severity = NoticeSeverity.WARNING)
        assertTrue(scopedNotices(listOf(global), routeId = RouteId("1")).isEmpty())
    }

    @Test
    fun `作用域公告命中当前线路_站点_方向才显示`() {
        val routeScoped = notice("route", NoticeScope(routeIds = setOf(RouteId("1"))))
        val otherRoute = notice("other", NoticeScope(routeIds = setOf(RouteId("2"))))
        val stopScoped = notice("stop", NoticeScope(stopIds = setOf(StopId("s1"))))
        val directionScoped = notice("dir", NoticeScope(routeIds = setOf(RouteId("1")), directionIds = setOf(DirectionId("0"))))

        val routeResult = scopedNotices(
            listOf(routeScoped, otherRoute, stopScoped),
            routeId = RouteId("1"),
        )
        assertEquals(listOf("route"), routeResult.map { it.id })

        val directionResult = scopedNotices(
            listOf(routeScoped, directionScoped),
            routeId = RouteId("1"),
            directionId = DirectionId("0"),
        )
        assertEquals(setOf("route", "dir"), directionResult.map { it.id }.toSet())

        val stationResult = scopedNotices(listOf(routeScoped, stopScoped), stopId = StopId("s1"))
        assertEquals(listOf("stop"), stationResult.map { it.id })
    }

    @Test
    fun `横幅排序_严重优先_发布时间倒序_id升序`() {
        val scope = NoticeScope(routeIds = setOf(RouteId("1")))
        val result = scopedNotices(
            listOf(
                notice("info", scope, NoticeSeverity.INFO, now.minusSeconds(10)),
                notice("severe-b", scope, NoticeSeverity.SEVERE, now.minusSeconds(60)),
                notice("severe-a", scope, NoticeSeverity.SEVERE, now.minusSeconds(60)),
                notice("warning", scope, NoticeSeverity.WARNING, now.minusSeconds(5)),
            ),
            routeId = RouteId("1"),
        )
        assertEquals(listOf("severe-a", "severe-b", "warning", "info"), result.map { it.id })
    }

    @Test
    fun `可选时段_当前不在生效期则隐藏`() {
        val scope = NoticeScope(routeIds = setOf(RouteId("1")))
        val expired = notice(
            "expired",
            scope,
            activePeriods = listOf(TimeRange(now.minusSeconds(120), now.minusSeconds(60))),
        )
        val current = notice(
            "current",
            scope,
            activePeriods = listOf(TimeRange(now.minusSeconds(60), now.plusSeconds(60))),
        )
        val result = scopedNotices(
            listOf(expired, current),
            routeId = RouteId("1"),
            activeAt = now,
        )
        assertEquals(listOf("current"), result.map { it.id })
    }

    @Test
    fun `旧全局公告无装饰_富公告有装饰`() {
        val legacy = Notice(id = "old", title = "t", body = "b")
        assertFalse(legacy.hasNoticeDecorations())

        val rich = legacy.copy(
            severity = NoticeSeverity.SEVERE,
            cause = NoticeCause.CONSTRUCTION,
            effect = NoticeEffect.DETOUR,
            url = "https://example.org",
        )
        assertTrue(rich.hasNoticeDecorations())
    }
}
