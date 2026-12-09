package io.allbus.feature.notices

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.allbus.core.designsystem.theme.AllBusTheme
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 公告卡渲染:分类/作用域/图片/链接/TTS/时段;缺省字段不渲染区块。 */
@RunWith(AndroidJUnit4::class)
class NoticeCardTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun richNoticeRendersSeverityScopeImageLinkAndOpensUrl() {
        var opened: String? = null
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeCard(notice = richNotice(), onOpenUrl = { opened = it })
            }
        }

        compose.onNodeWithTag("notice/card/n-1").assertIsDisplayed()
        compose.onNodeWithTag("notice/severity").assertIsDisplayed()
        compose.onNodeWithTag("notice/scope/n-1").assertIsDisplayed()
        compose.onNodeWithTag("notice/image/n-1").assertIsDisplayed()
        compose.onNodeWithTag("notice/tts/n-1").assertIsDisplayed()
        compose.onNodeWithTag("notice/period/n-1").assertIsDisplayed()
        compose.onNodeWithTag("notice/link/n-1").performClick()
        assertEquals("https://example.org/notice/1", opened)
    }

    @Test
    fun legacyGlobalNoticeRendersOnlyLegacyBlocks() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeCard(
                    notice = Notice(id = "old", title = "扫码乘车上线", body = "旧公告"),
                    onOpenUrl = {},
                )
            }
        }

        compose.onNodeWithTag("notice/card/old").assertIsDisplayed()
        compose.onNodeWithTag("notice/severity").assertDoesNotExist()
        compose.onNodeWithTag("notice/scope/old").assertDoesNotExist()
        compose.onNodeWithTag("notice/image/old").assertDoesNotExist()
        compose.onNodeWithTag("notice/link/old").assertDoesNotExist()
        compose.onNodeWithTag("notice/tts/old").assertDoesNotExist()
        compose.onNodeWithTag("notice/period/old").assertDoesNotExist()
    }

    private fun richNotice(): Notice = Notice(
        id = "n-1",
        title = "1路绕行",
        body = "因施工临时改道",
        publishedAt = Instant.parse("2026-11-10T01:00:00Z"),
        severity = NoticeSeverity.SEVERE,
        cause = NoticeCause.CONSTRUCTION,
        effect = NoticeEffect.DETOUR,
        url = "https://example.org/notice/1",
        imageUrl = "https://example.org/a.png",
        imageAlt = "示意图",
        ttsTitle = "语音标题",
        ttsBody = "因中山路道路施工，1路临时改经人民大道，请乘客留意站牌变化。",
        scopes = listOf(
            NoticeScope(
                routeIds = setOf(RouteId("1")),
                stopIds = setOf(StopId("人民广场")),
                directionIds = setOf(DirectionId("0")),
            ),
            // 审查修复(P2):第二个实体独立成 scope,显示为「… 或 …」
            NoticeScope(routeIds = setOf(RouteId("9"))),
        ),
        activePeriods = listOf(
            TimeRange(
                start = Instant.parse("2026-11-20T00:00:00Z"),
                end = Instant.parse("2026-12-31T16:00:00Z"),
            ),
        ),
    )
}
