package io.allbus.feature.notices

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import coil.ComponentRegistry
import coil.ImageLoader
import coil.decode.DataSource
import coil.request.DefaultRequestOptions
import coil.request.Disposable
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.StopId
import io.allbus.core.model.TimeRange
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 公告详情界面回归：
 * - 完整公告渲染封面/主标题/元信息/信息卡四行（影响含受影响站点名）/正文/查看原文/语音播报；
 * - 缺字段公告隐藏无数据区块（无图不渲染封面节点）；
 * - 待生效公告标出生效时刻；
 * - 空态/不可用提示。
 * 封面加载用替身 [ImageLoader]（成功回 1px 位图、失败回 ErrorResult），不发真实网络。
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
                    coverImageLoader = FakeCoverImageLoader(succeed = true),
                )
            }
        }

        compose.onNodeWithTag("notice/detail-cover").assertIsDisplayed()
        compose.onNodeWithContentDescription("站点调整示意图").assertExists()
        compose.onNodeWithTag("notice/detail/title").assertIsDisplayed()
        compose.onNodeWithText("周末部分站点临时停靠调整").assertIsDisplayed()
        compose.onNodeWithText("运营公告").assertExists()
        compose.onNodeWithTag("notice/detail/meta-details").assertTextContains("未读", substring = true)
        compose.onNodeWithTag("notice/detail/info/cause").assertIsDisplayed()
        compose.onNodeWithText("科技园②站、深大地铁站", substring = true).assertExists()
        compose.onNodeWithTag("notice/detail/info/period").assertIsDisplayed()
        compose.onNodeWithText("即时生效").assertExists()
        // 封面把正文推到首屏外：滚动到正文再断言（与下方 TTS 同口径）。
        compose.onNodeWithTag("notice/detail/body").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("notice/detail/open-original").performScrollTo().performClick()
        assertEquals("https://example.org/notice/1", openedUrl)
        compose.onNodeWithTag("notice/detail/tts").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("notice/detail/type").assertTextContains("运营公告")
        compose.onNodeWithText("语音播报").assertExists()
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

        compose.onNodeWithTag("notice/detail-cover").assertDoesNotExist()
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
    fun `语音播报中显示停止播报并回调切换`() {
        var toggled = false
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeDetailScaffold(
                    state = NoticeDetailUiState.Content(
                        notice = Notice(id = "n1", title = "公告", body = "正文"),
                        isRead = false,
                    ),
                    ttsStatus = NoticeTtsStatus.Speaking,
                    onToggleTts = { toggled = true },
                    now = now,
                )
            }
        }

        compose.onNodeWithTag("notice/detail/tts").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("停止播报").assertExists()
        compose.onNodeWithTag("notice/detail/tts").performClick()
        assertTrue(toggled)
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

    @Test
    fun `封面加载失败时隐藏封面区块且不影响正文`() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeDetailScaffold(
                    state = NoticeDetailUiState.Content(
                        notice = completeNotice(),
                        isRead = false,
                    ),
                    onOpenUrl = {},
                    ttsStatus = NoticeTtsStatus.Ready,
                    now = now,
                    coverImageLoader = FakeCoverImageLoader(succeed = false),
                )
            }
        }

        compose.onNodeWithTag("notice/detail-cover").assertDoesNotExist()
        compose.onNodeWithTag("notice/detail/title").assertIsDisplayed()
        compose.onNodeWithTag("notice/detail/body").assertIsDisplayed()
    }

    private fun completeNotice(): Notice = Notice(
        id = "n1",
        title = "周末部分站点临时停靠调整",
        body = "受道路施工影响，3 个站点临时调整停靠位置。",
        publishedAt = Instant.parse("2026-12-05T02:00:00Z"),
        cause = NoticeCause.CONSTRUCTION,
        effect = NoticeEffect.STOP_MOVED,
        url = "https://example.org/notice/1",
        imageUrl = "https://example.org/notice/1.png",
        imageAlt = "站点调整示意图",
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

/**
 * 封面替身 loader：不发网络。成功回 1x1 位图（MEMORY），失败回带异常的 ErrorResult，
 * 让 Robolectric 用例确定性地覆盖「显示封面」与「失败隐藏」两态。Coil 缓存里没有
 * coil-test 的 FakeImageLoader，故手写最小 [ImageLoader] 实现。
 */
private class FakeCoverImageLoader(private val succeed: Boolean) : ImageLoader {
    override val defaults: DefaultRequestOptions = DefaultRequestOptions()
    override val components: ComponentRegistry = ComponentRegistry()
    override val memoryCache = null
    override val diskCache = null

    override fun enqueue(request: ImageRequest): Disposable {
        val deferred = CompletableDeferred<ImageResult>()
        val result: ImageResult = if (succeed) {
            SuccessResult(
                drawable = BitmapDrawable(
                    Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
                ),
                request = request,
                dataSource = DataSource.MEMORY,
            )
        } else {
            ErrorResult(
                drawable = null,
                request = request,
                throwable = IllegalStateException("fake cover failure"),
            )
        }
        deferred.complete(result)
        return object : Disposable {
            override val job = deferred
            override val isDisposed: Boolean
                get() = deferred.isCompleted
            override fun dispose() = Unit
        }
    }

    override suspend fun execute(request: ImageRequest): ImageResult = enqueue(request).job.await()

    override fun shutdown() = Unit

    override fun newBuilder(): ImageLoader.Builder = error("FakeCoverImageLoader does not support newBuilder")
}
