package io.allbus.feature.notices

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.StopId
import io.allbus.core.model.TimeRange
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 公告详情界面回归：
 * - 完整公告渲染主标题/元信息/信息卡四行（影响含受影响站点名）/正文/查看原文/语音播报；
 * - 缺字段公告隐藏无数据区块；
 * - 待生效公告标出生效时刻；
 * - 空态/不可用提示。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN")
class NoticeDetailScreenSpec {

    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2026-12-17T00:00:00Z")

    @Test
    fun `完整公告渲染各区块并可查看原文`() {
        var openedUrl: String? = null
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeDetailScaffold(
                    state = NoticeDetailUiState.Content(
                        notice = completeNotice(),
                        isRead = false,
                        stopNames = mapOf(
                            StopId("s1") to "科技园②站",
                            StopId("s2") to "深大地铁站",
                        ),
                    ),
                    onOpenUrl = { openedUrl = it },
                    ttsStatus = NoticeTtsStatus.Ready,
                    now = now,
                )
            }
        }

        compose.onNodeWithTag("notice/detail/title").assertIsDisplayed()
        compose.onNodeWithText("周末部分站点临时停靠调整").assertIsDisplayed()
        compose.onNodeWithText("运营公告").assertExists()
        compose.onNodeWithTag("notice/detail/meta-details").assertTextContains("未读", substring = true)
        compose.onNodeWithTag("notice/detail/info/cause").assertIsDisplayed()
        compose.onNodeWithText("科技园②站、深大地铁站", substring = true).assertExists()
        compose.onNodeWithTag("notice/detail/info/period").assertIsDisplayed()
        compose.onNodeWithText("即时生效").assertExists()
        compose.onNodeWithTag("notice/detail/body").assertIsDisplayed()
        compose.onNodeWithTag("notice/detail/open-original").performClick()
        assertEquals("https://example.org/notice/1", openedUrl)
        compose.onNodeWithTag("notice/detail/tts").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `缺字段公告隐藏无数据区块`() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeDetailScaffold(
                    state = NoticeDetailUiState.Content(
                        notice = Notice(
                            id = "minimal",
                            title = "系统维护说明",
                            body = "系统将于本周日凌晨进行例行维护。",
                            publishedAt = Instant.parse("2026-12-03T02:00:00Z"),
                        ),
                        isRead = true,
                    ),
                    onOpenUrl = {},
                    ttsStatus = NoticeTtsStatus.Ready,
                    now = now,
                )
            }
        }

        compose.onNodeWithTag("notice/detail/title").assertIsDisplayed()
        compose.onNodeWithTag("notice/detail/meta-details").assertTextContains("已读", substring = true)
        compose.onNodeWithTag("notice/detail/info/cause").assertDoesNotExist()
        compose.onNodeWithTag("notice/detail/info/effect").assertDoesNotExist()
        compose.onNodeWithTag("notice/detail/info/period").assertDoesNotExist()
        compose.onNodeWithTag("notice/detail/info/effective").assertIsDisplayed()
        compose.onNodeWithTag("notice/detail/body").assertIsDisplayed()
        compose.onNodeWithTag("notice/detail/open-original").assertDoesNotExist()
    }

    @Test
    fun `待生效公告标出生效时刻与类型`() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeDetailScaffold(
                    state = NoticeDetailUiState.Content(
                        notice = Notice(
                            id = "upcoming",
                            title = "B737 线路时刻调整",
                            body = "新时刻表将于 12 月 20 日起执行。",
                            publishedAt = Instant.parse("2026-12-04T02:00:00Z"),
                            activePeriods = listOf(
                                TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null),
                            ),
                        ),
                        isRead = false,
                    ),
                    onOpenUrl = {},
                    ttsStatus = NoticeTtsStatus.Ready,
                    now = now,
                )
            }
        }

        compose.onNodeWithText("待生效").assertExists()
        compose.onNodeWithTag("notice/detail/meta-details").assertTextContains("生效 ", substring = true)
        compose.onNodeWithTag("notice/detail/info/period").assertIsDisplayed()
        compose.onNodeWithTag("notice/detail/info/effective").assertIsDisplayed()
    }

    @Test
    fun `找不到公告显示空态`() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeDetailScaffold(
                    state = NoticeDetailUiState.NotFound,
                    now = now,
                )
            }
        }

        compose.onNodeWithText("公告详情").assertIsDisplayed()
        compose.onNodeWithTag("notice/detail/not-found").assertIsDisplayed()
        compose.onNodeWithText("公告不存在或已过期").assertIsDisplayed()
    }

    @Test
    fun `语音播报不可用_禁用按钮并提示`() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeDetailScaffold(
                    state = NoticeDetailUiState.Content(
                        notice = Notice(id = "n1", title = "公告", body = "正文"),
                        isRead = false,
                    ),
                    ttsStatus = NoticeTtsStatus.Unavailable,
                    now = now,
                )
            }
        }

        compose.onNodeWithTag("notice/detail/tts").assertIsNotEnabled()
        compose.onNodeWithTag("notice/detail/tts-unavailable").assertIsDisplayed()
        compose.onNodeWithText("当前设备不支持语音播报").assertIsDisplayed()
    }

    private fun completeNotice(): Notice = Notice(
        id = "n1",
        title = "周末部分站点临时停靠调整",
        body = "受道路施工影响，3 个站点临时调整停靠位置。",
        publishedAt = Instant.parse("2026-12-05T02:00:00Z"),
        cause = NoticeCause.CONSTRUCTION,
        effect = NoticeEffect.STOP_MOVED,
        url = "https://example.org/notice/1",
        scopes = listOf(
            NoticeScope(stopIds = setOf(StopId("s1"), StopId("s2"))),
        ),
        activePeriods = listOf(
            TimeRange(
                start = Instant.parse("2026-12-05T01:00:00Z"),
                end = Instant.parse("2026-12-06T03:00:00Z"),
            ),
        ),
    )
}
