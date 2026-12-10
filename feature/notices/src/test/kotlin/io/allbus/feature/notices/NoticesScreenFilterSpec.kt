package io.allbus.feature.notices

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.TransitClient
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Capability
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.Page
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.testClient
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 公告屏筛选区回归:
 * - 连续点多个严重度 chip 不崩溃(PagingData 不允许二次 filter,筛选必须重建 Pager);
 * - 数据源没有严重度分类时 chips 降级隐藏;
 * - 数据源不支持公告时显示降级文案而不是「网络异常」。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN")
class NoticesScreenFilterSpec {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `连续切换严重度筛选不崩溃`() {
        val fake = backend()
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    listOf(
                        notice("n-severe", NoticeSeverity.SEVERE),
                        notice("n-warning", NoticeSeverity.WARNING),
                        notice("n-info", NoticeSeverity.INFO),
                    ),
                ),
            )
        }
        compose.setContent { AllBusTheme(isDynamicColor = false) { NoticesScreen(NoticesViewModel(client(fake))) } }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/filter/severe").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/filter/severe").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("notice/card/n-severe").assertExists()
        compose.onNodeWithTag("notice/card/n-warning").assertDoesNotExist()

        // 第二次点击曾经会因同一 PagingData 二次 filter 抛异常
        compose.onNodeWithTag("notice/filter/warning").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("notice/card/n-warning").assertExists()
        compose.onNodeWithTag("notice/card/n-severe").assertDoesNotExist()
    }

    @Test
    fun `数据源无严重度分类时隐藏筛选chips`() {
        val fake = backend()
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(Page(listOf(notice("n-plain", NoticeSeverity.UNKNOWN))))
        }
        compose.setContent { AllBusTheme(isDynamicColor = false) { NoticesScreen(NoticesViewModel(client(fake))) } }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/card/n-plain").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/filters").assertDoesNotExist()
    }

    @Test
    fun `数据源不支持公告时显示降级文案且隐藏筛选chips`() {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        compose.setContent { AllBusTheme(isDynamicColor = false) { NoticesScreen(NoticesViewModel(client(fake))) } }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/unsupported").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/unsupported").assertExists()
        compose.onNodeWithTag("notice/filters").assertDoesNotExist()
    }

    private fun backend(): FakeBackend =
        FakeBackend(fakeManifest(capabilities = setOf(Capability.NOTICES)))

    private fun notice(id: String, severity: NoticeSeverity): Notice =
        Notice(id = id, title = "公告 $id", body = "内容", severity = severity)

    private fun client(backend: FakeBackend): TransitClient = testClient(backend)
}
