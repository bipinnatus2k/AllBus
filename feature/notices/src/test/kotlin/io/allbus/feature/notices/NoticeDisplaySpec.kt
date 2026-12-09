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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 公告卡显隐与筛选(UI 只渲染 flags 为真的区块;旧全局公告保持原样)。 */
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

    @Test
    fun `严重度筛选`() {
        val severe = Notice("a", "a", "", severity = NoticeSeverity.SEVERE)
        val warning = Notice("b", "b", "", severity = NoticeSeverity.WARNING)
        val info = Notice("c", "c", "", severity = NoticeSeverity.INFO)
        val unknown = Notice("d", "d", "")
        val all = listOf(severe, warning, info, unknown)

        assertEquals(all, all.filter { NoticeSeverityFilter.ALL.matches(it) })
        assertEquals(listOf(severe), all.filter { NoticeSeverityFilter.SEVERE.matches(it) })
        assertEquals(listOf(warning), all.filter { NoticeSeverityFilter.WARNING.matches(it) })
        assertEquals(listOf(info), all.filter { NoticeSeverityFilter.INFO.matches(it) })
    }
}
