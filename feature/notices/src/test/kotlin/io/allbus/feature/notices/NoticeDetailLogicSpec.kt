package io.allbus.feature.notices

import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.StopId
import io.allbus.core.model.TimeRange
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 公告详情纯逻辑：受影响站点拼接、时段/生效格式化、元信息行、播报文案。 */
class NoticeDetailLogicSpec {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val now = Instant.parse("2026-12-17T00:00:00Z")

    private val periodLabels = NoticePeriodLabels(
        rangeSeparator = "–",
        fromFormat = "自 %1\$s 起",
        untilFormat = "至 %1\$s",
        ongoing = "持续生效",
        joined = "；",
    )

    @Test
    fun `受影响站点_跨作用域并集去重排序_无解析降级stopId`() {
        val notice = Notice(
            id = "n1",
            title = "站点调整",
            body = "正文",
            scopes = listOf(
                NoticeScope(stopIds = setOf(StopId("s3"), StopId("s1"))),
                NoticeScope(stopIds = setOf(StopId("s2"), StopId("s1"))),
            ),
        )
        val ids = affectedStopIds(notice)
        assertEquals(listOf("s1", "s2", "s3"), ids.map { it.raw })

        val names = mapOf(StopId("s1") to "科技园②站", StopId("s2") to "  ")
        assertEquals(listOf("科技园②站", "s2", "s3"), affectedStopNames(ids, names))
        assertEquals("科技园②站、s2、s3", formatAffectedStops(ids, names, "、"))
    }

    @Test
    fun `影响文案_effect与站点拼接_皆无返回null`() {
        val ids = listOf(StopId("s1"), StopId("s2"))
        val names = mapOf(StopId("s1") to "科技园②站", StopId("s2") to "深大地铁站")

        assertEquals(
            "站点迁移 · 科技园②站、深大地铁站",
            formatNoticeEffect("站点迁移", ids, names, "、", " · "),
        )
        assertEquals(
            "科技园②站、深大地铁站",
            formatNoticeEffect(null, ids, names, "、", " · "),
        )
        assertEquals("站点迁移", formatNoticeEffect("站点迁移", emptyList(), emptyMap(), "、", " · "))
        assertNull(formatNoticeEffect(null, emptyList(), emptyMap(), "、", " · "))
        assertNull(formatNoticeEffect("  ", emptyList(), emptyMap(), "、", " · "))
    }

    @Test
    fun `时段格式化_跨天设计稿形态与同日单边多段`() {
        val crossDay = TimeRange(
            start = Instant.parse("2026-12-05T01:00:00Z"), // 12/05 09:00 (+08)
            end = Instant.parse("2026-12-06T03:00:00Z"), // 12/06 11:00 (+08)
        )
        assertEquals("12/05–12/06 09:00–11:00", formatActivePeriods(listOf(crossDay), zone, periodLabels))

        val sameDay = TimeRange(
            start = Instant.parse("2026-12-05T01:00:00Z"), // 12/05 09:00
            end = Instant.parse("2026-12-05T03:00:00Z"), // 12/05 11:00
        )
        assertEquals("12/05 09:00–11:00", formatActivePeriods(listOf(sameDay), zone, periodLabels))

        val fromOnly = TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null)
        assertEquals("自 12/20 09:00 起", formatActivePeriods(listOf(fromOnly), zone, periodLabels))

        val untilOnly = TimeRange(start = null, end = Instant.parse("2026-12-06T03:00:00Z"))
        assertEquals("至 12/06 11:00", formatActivePeriods(listOf(untilOnly), zone, periodLabels))

        assertEquals("持续生效", formatActivePeriods(listOf(TimeRange()), zone, periodLabels))
        assertEquals("", formatActivePeriods(emptyList(), zone, periodLabels))

        val joined = formatActivePeriods(listOf(crossDay, fromOnly), zone, periodLabels)
        assertEquals("12/05–12/06 09:00–11:00；自 12/20 09:00 起", joined)
    }

    @Test
    fun `生效文案_未来时段取最近_否则即时生效`() {
        val periods = listOf(
            TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null),
            TimeRange(start = Instant.parse("2026-12-18T01:00:00Z"), end = null),
        )
        val effective = noticeEffective(periods, now)
        assertTrue(effective is NoticeEffective.Upcoming)
        assertEquals(Instant.parse("2026-12-18T01:00:00Z"), (effective as NoticeEffective.Upcoming).at)
        assertEquals("12/18 09:00", noticeEffectiveValue(effective, zone, "即时生效"))

        val immediate = noticeEffective(
            listOf(TimeRange(start = Instant.parse("2026-12-01T01:00:00Z"), end = null)),
            now,
        )
        assertEquals(NoticeEffective.Immediate, immediate)
        assertEquals("即时生效", noticeEffectiveValue(immediate, zone, "即时生效"))

        assertEquals(NoticeEffective.Immediate, noticeEffective(emptyList(), now))
    }

    @Test
    fun `元信息行_类型日期已读与待生效时刻`() {
        val published = Instant.parse("2026-12-05T02:00:00Z")
        val operational = Notice(
            id = "n1",
            title = "周末部分站点临时停靠调整",
            body = "正文",
            publishedAt = published,
            cause = NoticeCause.CONSTRUCTION,
        )
        val unread = noticeMetaInfo(operational, isRead = false, now = now, zone = zone)
        assertEquals(NoticeType.OPERATIONAL, unread.type)
        assertEquals("2026-12-05", unread.publishedDate)
        assertEquals(NoticeReadState.UNREAD, unread.readState)
        assertNull(unread.effectiveAt)
        assertEquals(
            "2026-12-05 未读",
            formatNoticeMetaDetails(unread, "未读", "已读", "生效 %1\$s", zone),
        )

        val read = noticeMetaInfo(operational, isRead = true, now = now, zone = zone)
        assertEquals(NoticeReadState.READ, read.readState)
        assertEquals(
            "2026-12-05 已读",
            formatNoticeMetaDetails(read, "未读", "已读", "生效 %1\$s", zone),
        )

        val upcoming = Notice(
            id = "n2",
            title = "B737 线路时刻调整",
            body = "正文",
            publishedAt = Instant.parse("2026-12-04T02:00:00Z"),
            activePeriods = listOf(TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null)),
        )
        val upcomingMeta = noticeMetaInfo(upcoming, isRead = false, now = now, zone = zone)
        assertEquals(NoticeType.UPCOMING, upcomingMeta.type)
        assertEquals(Instant.parse("2026-12-20T01:00:00Z"), upcomingMeta.effectiveAt)
        assertEquals(
            "2026-12-04 未读 生效 12/20 09:00",
            formatNoticeMetaDetails(upcomingMeta, "未读", "已读", "生效 %1\$s", zone),
        )

        val noDate = noticeMetaInfo(
            Notice(id = "n3", title = "无发布时间", body = "正文"),
            isRead = false,
            now = now,
            zone = zone,
        )
        assertNull(noDate.publishedDate)
        assertEquals("未读", formatNoticeMetaDetails(noDate, "未读", "已读", "生效 %1\$s", zone))
    }

    @Test
    fun `语音播报文案_优先tts字段并先标题后正文`() {
        val notice = Notice(
            id = "n1",
            title = "标题",
            body = "正文",
            ttsTitle = "语音标题",
            ttsBody = "语音正文",
        )
        val speech = noticeSpeech(notice)
        assertEquals(
            NoticeSpeech(
                title = "语音标题",
                body = "语音正文",
                utteranceId = "notice:n1",
            ),
            speech,
        )
        assertEquals("语音标题。语音正文", speech?.text)

        val fallback = noticeSpeech(Notice(id = "n2", title = "仅标题", body = "正文"))
        assertEquals("仅标题。正文", fallback?.text)

        val blankTts = noticeSpeech(Notice(id = "n3", title = "标题", body = "正文", ttsTitle = " ", ttsBody = ""))
        assertEquals("标题。正文", blankTts?.text)

        assertNull(noticeSpeech(Notice(id = "n4", title = " ", body = "")))
        assertEquals("仅正文", noticeSpeech(Notice(id = "n5", title = "", body = "仅正文"))?.text)
    }

    @Test
    fun `待生效公告类型与元信息一致_影响判定复用现有标签口径`() {
        val upcoming = Notice(
            id = "n1",
            title = "时刻调整",
            body = "正文",
            cause = NoticeCause.UNKNOWN,
            effect = NoticeEffect.UNKNOWN,
            activePeriods = listOf(TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null)),
        )
        assertEquals(NoticeType.UPCOMING, noticeMetaInfo(upcoming, false, now, zone).type)
    }
}
