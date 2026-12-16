package io.allbus.feature.notices

import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TimeRange
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** 公告列表纯逻辑：类型判定、作用域筛选、未读置顶分组、升降序、未读计数。 */
class NoticeListLogicSpec {

    private val now = Instant.parse("2026-12-17T00:00:00Z")

    @Test
    fun `类型判定_未来开始时段优先为待生效`() {
        val notice = Notice(
            id = "n1",
            title = "B737 线路时刻调整",
            body = "新时刻表将于 12 月 20 日起执行",
            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("B737")))),
            activePeriods = listOf(TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null)),
        )
        assertEquals(NoticeType.UPCOMING, noticeType(notice, now))
    }

    @Test
    fun `类型判定_有作用域或运营字段为运营公告`() {
        val scoped = Notice(id = "s", title = "停靠调整", body = "", scopes = listOf(NoticeScope(stopIds = setOf(StopId("s1")))))
        val caused = Notice(id = "c", title = "施工", body = "", cause = NoticeCause.CONSTRUCTION)
        val effected = Notice(id = "e", title = "绕行", body = "", effect = NoticeEffect.DETOUR)
        val period = Notice(
            id = "p",
            title = "时段",
            body = "",
            activePeriods = listOf(TimeRange(start = Instant.parse("2026-12-01T00:00:00Z"), end = null)),
        )
        listOf(scoped, caused, effected, period).forEach { notice ->
            assertEquals(notice.id, NoticeType.OPERATIONAL, noticeType(notice, now))
        }
    }

    @Test
    fun `类型判定_全局公告按系统关键词区分产品更新与系统通知`() {
        val product = Notice(id = "p", title = "天气全屏页现已上线", body = "首页天气卡片可展开查看 7 日趋势")
        val system = Notice(id = "s", title = "隐私政策更新说明", body = "更新了个人信息收集与第三方共享说明")
        assertEquals(NoticeType.PRODUCT_UPDATE, noticeType(product, now))
        assertEquals(NoticeType.SYSTEM_NOTICE, noticeType(system, now))
    }

    @Test
    fun `筛选分段_全部线路站点按作用域实体过滤`() {
        val route = Notice(id = "r", title = "", body = "", scopes = listOf(NoticeScope(routeIds = setOf(RouteId("1")))))
        val stop = Notice(id = "s", title = "", body = "", scopes = listOf(NoticeScope(stopIds = setOf(StopId("x")))))
        val both = Notice(
            id = "b",
            title = "",
            body = "",
            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("2")), stopIds = setOf(StopId("y")))),
        )
        val directionOnly = Notice(id = "d", title = "", body = "", scopes = listOf(NoticeScope(directionIds = setOf(DirectionId("0")))))
        val global = Notice(id = "g", title = "", body = "")
        val all = listOf(route, stop, both, directionOnly, global)

        assertEquals(all, all.filter { NoticeScopeFilter.ALL.matches(it) })
        assertEquals(listOf(route, both, directionOnly), all.filter { NoticeScopeFilter.ROUTE.matches(it) })
        assertEquals(listOf(stop, both), all.filter { NoticeScopeFilter.STOP.matches(it) })
    }

    @Test
    fun `未读置顶_已读在下_组内按发布时间倒序`() {
        val unreadOld = notice("u-old", "2026-12-01T00:00:00Z")
        val unreadNew = notice("u-new", "2026-12-05T00:00:00Z")
        val readOld = notice("r-old", "2026-11-01T00:00:00Z")
        val readNew = notice("r-new", "2026-11-20T00:00:00Z")
        val rows = buildNoticeRows(
            notices = listOf(readOld, unreadOld, readNew, unreadNew),
            readIds = setOf("r-old", "r-new"),
            now = now,
        )

        assertEquals(
            listOf(
                "header:UNREAD:2",
                "u-new",
                "u-old",
                "header:READ:2",
                "r-new",
                "r-old",
            ),
            rows.map(::rowKey),
        )
        assertEquals(NoticeType.OPERATIONAL, (rows[1] as NoticeListRow.NoticeItem).type)
        assertEquals(true, (rows[4] as NoticeListRow.NoticeItem).isRead)
    }

    @Test
    fun `最早在前_组内升序`() {
        val old = notice("old", "2026-12-01T00:00:00Z")
        val mid = notice("mid", "2026-12-03T00:00:00Z")
        val new = notice("new", "2026-12-05T00:00:00Z")
        val rows = buildNoticeRows(
            notices = listOf(new, old, mid),
            readIds = setOf("mid"),
            sortOrder = NoticeSortOrder.OLDEST_FIRST,
            now = now,
        )
        assertEquals(
            listOf("header:UNREAD:2", "old", "new", "header:READ:1", "mid"),
            rows.map(::rowKey),
        )
    }

    @Test
    fun `全部已读_合并单流不显示组头`() {
        val a = notice("a", "2026-12-01T00:00:00Z")
        val b = notice("b", "2026-12-05T00:00:00Z")
        val rows = buildNoticeRows(notices = listOf(a, b), readIds = setOf("a", "b"), now = now)
        assertEquals(listOf("b", "a"), rows.map(::rowKey))
        assertEquals(0, countUnread(listOf(a, b), setOf("a", "b")))
    }

    @Test
    fun `筛选后计数与分组一致_缺少发布时间按最早处理且 id 兜底稳定`() {
        val routeUnread = Notice(
            id = "r2",
            title = "",
            body = "",
            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("1")))),
        )
        val routeRead = Notice(
            id = "r1",
            title = "",
            body = "",
            publishedAt = Instant.parse("2026-12-02T00:00:00Z"),
            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("1")))),
        )
        val stopUnread = Notice(
            id = "s1",
            title = "",
            body = "",
            scopes = listOf(NoticeScope(stopIds = setOf(StopId("s1")))),
        )
        val notices = listOf(routeUnread, routeRead, stopUnread)
        val readIds = setOf("r1")

        assertEquals(2, countUnread(notices, readIds, NoticeScopeFilter.ALL))
        assertEquals(1, countUnread(notices, readIds, NoticeScopeFilter.ROUTE))
        assertEquals(1, countUnread(notices, readIds, NoticeScopeFilter.STOP))

        val rows = buildNoticeRows(
            notices = notices,
            readIds = readIds,
            filter = NoticeScopeFilter.ROUTE,
            now = now,
        )
        assertEquals(
            listOf("header:UNREAD:1", "r2", "header:READ:1", "r1"),
            rows.map(::rowKey),
        )
        // 缺省 publishedAt 视为 EPOCH：默认倒序排在有效发布时间之后
        val asc = buildNoticeRows(
            notices = listOf(notice("has-time", "2026-01-01T00:00:00Z"), notice("no-time", null)),
            readIds = emptySet(),
            sortOrder = NoticeSortOrder.OLDEST_FIRST,
            now = now,
        )
        assertEquals(listOf("no-time", "has-time"), asc.map(::rowKey))
    }

    private fun notice(id: String, publishedAt: String?): Notice = Notice(
        id = id,
        title = "公告 $id",
        body = "内容",
        publishedAt = publishedAt?.let(Instant::parse),
        cause = NoticeCause.CONSTRUCTION,
    )

    private fun rowKey(row: NoticeListRow): String = when (row) {
        is NoticeListRow.GroupHeader -> "header:${row.group.name}:${row.count}"
        is NoticeListRow.NoticeItem -> row.notice.id
    }
}
