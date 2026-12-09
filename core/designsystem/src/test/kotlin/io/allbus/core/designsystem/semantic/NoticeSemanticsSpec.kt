package io.allbus.core.designsystem.semantic

import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TimeRange
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 场景化公告的纯语义(横幅过滤/排序;不依赖 Compose)。 */
class NoticeSemanticsSpec {

    private val now = Instant.parse("2026-11-10T09:00:00Z")

    /** [scopes] 传 NoticeScope() 等价于不限定(全命中);全局公告 = 不传。 */
    private fun notice(
        id: String,
        scopes: List<NoticeScope> = emptyList(),
        severity: NoticeSeverity = NoticeSeverity.UNKNOWN,
        publishedAt: Instant? = now,
        activePeriods: List<TimeRange> = emptyList(),
    ) = Notice(
        id = id,
        title = id,
        body = "",
        publishedAt = publishedAt,
        severity = severity,
        scopes = scopes,
        activePeriods = activePeriods,
    )

    @Test
    fun `全局公告不进入场景横幅_即使有分类`() {
        val global = notice("global", severity = NoticeSeverity.WARNING)
        assertTrue(scopedNotices(listOf(global), routeId = RouteId("1")).isEmpty())
    }

    @Test
    fun `作用域公告命中当前线路_站点_方向才显示`() {
        val routeScoped = notice("route", listOf(NoticeScope(routeIds = setOf(RouteId("1")))))
        val otherRoute = notice("other", listOf(NoticeScope(routeIds = setOf(RouteId("2")))))
        val stopScoped = notice("stop", listOf(NoticeScope(stopIds = setOf(StopId("s1")))))
        val directionScoped = notice(
            "dir",
            listOf(NoticeScope(routeIds = setOf(RouteId("1")), directionIds = setOf(DirectionId("0")))),
        )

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

    /**
     * §19 informed_entity 多实体 OR:同一公告的 [route R1] 与 [stop s2] 两个实体,
     * 任一命中即整条公告相关(此前被 AND 合并时两条都要同时满足 → 漏公告)。
     */
    @Test
    fun `多实体作用域_任一实体命中即显示`() {
        val orScoped = notice(
            "or",
            listOf(
                NoticeScope(routeIds = setOf(RouteId("R1"))),
                NoticeScope(stopIds = setOf(StopId("s2"))),
            ),
        )
        // route 命中(不要求 stop 也命中)
        val byRoute = scopedNotices(listOf(orScoped), routeId = RouteId("R1"))
        assertEquals(listOf("or"), byRoute.map { it.id })
        // stop 命中(不要求 route 也命中)
        val byStop = scopedNotices(listOf(orScoped), stopId = StopId("s2"))
        assertEquals(listOf("or"), byStop.map { it.id })
        // 两个维度都不沾 → 不显示
        assertTrue(scopedNotices(listOf(orScoped), routeId = RouteId("R9"), stopId = StopId("s9")).isEmpty())
    }

    @Test
    fun `空实体不限定_任一上下文都命中`() {
        val unconstrained = notice("all", listOf(NoticeScope()))
        assertEquals(
            listOf("all"),
            scopedNotices(listOf(unconstrained), routeId = RouteId("1")).map { it.id },
        )
        assertEquals(
            listOf("all"),
            scopedNotices(listOf(unconstrained), stopId = StopId("s1")).map { it.id },
        )
    }

    @Test
    fun `横幅排序_严重优先_发布时间倒序_id升序`() {
        val scope = listOf(NoticeScope(routeIds = setOf(RouteId("1"))))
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
        val scope = listOf(NoticeScope(routeIds = setOf(RouteId("1"))))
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
}
