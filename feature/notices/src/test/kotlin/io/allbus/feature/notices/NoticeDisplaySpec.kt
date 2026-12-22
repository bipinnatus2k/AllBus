package io.allbus.feature.notices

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
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 公告卡显隐(UI 只渲染 flags 为真的区块;旧全局公告保持原样)。 */
class NoticeDisplaySpec {

    @Test
    fun `旧全局公告_所有新区块隐藏`() {
        val flags = Notice(id = "old", title = "旧公告", body = "正文").displayFlags()
        assertFalse(flags.hasSeverity)
        assertFalse(flags.hasCause)
        assertFalse(flags.hasEffect)
        assertFalse(flags.hasScope)
        assertFalse(flags.hasImage)
        assertFalse(flags.hasLink)
        assertFalse(flags.hasTts)
        assertFalse(flags.hasActivePeriods)
    }

    @Test
    fun `富公告_分类作用域图片链接TTS时段全部显示`() {
        val notice = Notice(
            id = "rich",
            title = "1路绕行",
            body = "施工",
            severity = NoticeSeverity.SEVERE,
            cause = NoticeCause.CONSTRUCTION,
            effect = NoticeEffect.DETOUR,
            url = "https://example.org/a",
            imageUrl = "https://example.org/a.png",
            imageAlt = "示意图",
            ttsTitle = "语音标题",
            ttsBody = "语音正文",
            scopes = listOf(
                NoticeScope(
                    routeIds = setOf(RouteId("1")),
                    stopIds = setOf(StopId("s1")),
                    directionIds = setOf(DirectionId("0")),
                ),
            ),
            activePeriods = listOf(TimeRange(Instant.parse("2026-11-10T00:00:00Z"), null)),
        ).displayFlags()
        assertTrue(notice.hasSeverity)
        assertTrue(notice.hasCause)
        assertTrue(notice.hasEffect)
        assertTrue(notice.hasScope)
        assertTrue(notice.hasImage)
        assertTrue(notice.hasLink)
        assertTrue(notice.hasTts)
        assertTrue(notice.hasActivePeriods)
    }

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = Instant.parse("2026-12-17T00:00:00Z")
    private val periodLabels = NoticePeriodLabels(
        rangeSeparator = "–",
        fromFormat = "自 %1\$s 起",
        untilFormat = "至 %1\$s",
        ongoing = "持续生效",
        joined = "；",
    )

    @Test
    fun `运营公告卡右上日期_有 activePeriods 显示日期区间_否则回退发布日期`() {
        val notice = Notice(
            id = "op",
            title = "停靠调整",
            body = "施工",
            publishedAt = Instant.parse("2026-12-05T02:00:00Z"),
            activePeriods = listOf(
                TimeRange(
                    start = Instant.parse("2026-12-05T01:00:00Z"),
                    end = Instant.parse("2026-12-06T03:00:00Z"),
                ),
            ),
        )
        assertEquals(
            "12/05–12/06",
            noticeHeaderDateText(notice, NoticeType.OPERATIONAL, now, zone, "生效 %1\$s", periodLabels),
        )

        val noPeriods = notice.copy(activePeriods = emptyList())
        assertEquals(
            "2026-12-05",
            noticeHeaderDateText(noPeriods, NoticeType.OPERATIONAL, now, zone, "生效 %1\$s", periodLabels),
        )
        assertNull(
            noticeHeaderDateText(noPeriods.copy(publishedAt = null), NoticeType.PRODUCT_UPDATE, now, zone, "生效 %1\$s", periodLabels),
        )
    }

    @Test
    fun `待生效卡右上日期_最近未来开始时刻`() {
        val upcoming = Notice(
            id = "up",
            title = "时刻调整",
            body = "正文",
            publishedAt = Instant.parse("2026-12-04T02:00:00Z"),
            activePeriods = listOf(
                TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null),
            ),
        )
        assertEquals(
            "生效 12/20 09:00",
            noticeHeaderDateText(upcoming, NoticeType.UPCOMING, now, zone, "生效 %1\$s", periodLabels),
        )
    }

    @Test
    fun `时段日期区间_同日跨日单边与多段`() {
        val crossDay = TimeRange(
            start = Instant.parse("2026-12-05T01:00:00Z"),
            end = Instant.parse("2026-12-06T03:00:00Z"),
        )
        val sameDay = TimeRange(
            start = Instant.parse("2026-12-05T01:00:00Z"),
            end = Instant.parse("2026-12-05T03:00:00Z"),
        )
        val fromOnly = TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null)
        val untilOnly = TimeRange(start = null, end = Instant.parse("2026-12-06T03:00:00Z"))

        assertEquals("12/05–12/06", formatNoticeHeaderPeriods(listOf(crossDay), zone, periodLabels))
        assertEquals("12/05", formatNoticeHeaderPeriods(listOf(sameDay), zone, periodLabels))
        assertEquals("自 12/20 起", formatNoticeHeaderPeriods(listOf(fromOnly), zone, periodLabels))
        assertEquals("至 12/06", formatNoticeHeaderPeriods(listOf(untilOnly), zone, periodLabels))
        assertEquals(
            "12/05–12/06；自 12/20 起",
            formatNoticeHeaderPeriods(listOf(crossDay, fromOnly), zone, periodLabels),
        )
        assertNull(formatNoticeHeaderPeriods(emptyList(), zone, periodLabels))
    }
}
