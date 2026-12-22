package io.allbus.feature.notices

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.NoticeReadRepository
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Capability
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.Page
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.testClient
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 公告屏界面回归:
 * - 筛选栏分段「全部/线路/站点」本地按作用域过滤 + 未读数;
 * - 未读置顶/已读在下,不渲染可见「未读/已读」组头(设计稿 166:1235);
 * - 点击卡片 markRead 并触发 onOpenNotice;已读后角标消失、未读数归零;
 * - 不支持/空态/错误重试分支;
 * - 排序菜单内容回调(最新/最早/一键已读)。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN")
class NoticesScreenSpec {

    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2026-12-17T00:00:00Z")

    @Test
    fun `分段筛选按作用域过滤并更新未读数`() {
        val fake = backend()
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    listOf(
                        notice("route", "线路公告", scopes = listOf(NoticeScope(routeIds = setOf(RouteId("B737"))))),
                        notice("stop", "站点公告", scopes = listOf(NoticeScope(stopIds = setOf(StopId("s1"))))),
                        notice("global", "全局公告"),
                    ),
                ),
            )
        }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        setScreen(fake, repo)

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/card/route").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/card/route").assertIsDisplayed()
        compose.onNodeWithTag("notice/card/stop").assertIsDisplayed()
        compose.onNodeWithTag("notice/card/global").assertIsDisplayed()
        compose.onNodeWithTag("notice/unread-count").assertTextEquals("3 条未读")

        compose.onNodeWithText("线路").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("notice/card/route").assertExists()
        compose.onNodeWithTag("notice/card/stop").assertDoesNotExist()
        compose.onNodeWithTag("notice/card/global").assertDoesNotExist()
        compose.onNodeWithTag("notice/unread-count").assertTextEquals("1 条未读")

        compose.onNodeWithText("站点").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("notice/card/stop").assertExists()
        compose.onNodeWithTag("notice/card/route").assertDoesNotExist()
        compose.onNodeWithTag("notice/card/global").assertDoesNotExist()

        compose.onNodeWithText("全部").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("notice/card/route").assertExists()
        compose.onNodeWithTag("notice/card/stop").assertExists()
        compose.onNodeWithTag("notice/card/global").assertExists()
    }

    @Test
    fun `点击公告卡标记已读并回调打开详情`() {
        val fake = backend()
        fake.noticesHandler = { _, _ -> TransitOutcome.Ok(Page(listOf(notice("n1", "标题一")))) }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        var opened: Notice? = null
        setScreen(fake, repo, onOpenNotice = { opened = it })

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/card/n1").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/unread/n1", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("notice/unread-count").assertTextEquals("1 条未读")

        compose.onNodeWithTag("notice/card/n1").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/unread/n1", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        assertEquals("n1", opened?.id)
        compose.onNodeWithTag("notice/unread-count").assertTextEquals("0 条未读")
        assertEquals(setOf("n1"), runBlocking { repo.readIds().first() })
    }

    @Test
    fun `未读置顶且不渲染组头_全部已读后合并单流`() {
        val fake = backend()
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    listOf(
                        notice("unread", "未读公告", publishedAt = "2026-12-05T00:00:00Z"),
                        notice("read", "已读公告", publishedAt = "2026-12-04T00:00:00Z"),
                    ),
                ),
            )
        }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        runBlocking { repo.markRead("read") }
        setScreen(fake, repo)

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/card/unread").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/card/read").assertExists()
        compose.onNodeWithTag("notice/group/unread").assertDoesNotExist()
        compose.onNodeWithTag("notice/group/read").assertDoesNotExist()
        compose.onNodeWithTag("notice/unread/unread", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("notice/unread/read", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("notice/unread-count").assertTextEquals("1 条未读")

        // 把余下未读点掉后全部已读合并为单流,仍未出现组头
        compose.onNodeWithTag("notice/card/unread").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/unread/unread", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("notice/group/unread").assertDoesNotExist()
        compose.onNodeWithTag("notice/group/read").assertDoesNotExist()
        compose.onNodeWithTag("notice/unread-count").assertTextEquals("0 条未读")
    }

    @Test
    fun `顶栏菜单可打开并触发排序与一键已读`() {
        val fake = backend()
        fake.noticesHandler = { _, _ -> TransitOutcome.Ok(Page(listOf(notice("n1", "标题一")))) }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticesScreen(
                    viewModel = NoticesViewModel(client(fake), repo, now = { now }),
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/card/n1").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/menu").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/menu/sort_oldest").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/menu/sort_oldest").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("notice/menu/mark_all_read").assertDoesNotExist()

        compose.onNodeWithTag("notice/menu").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/menu/mark_all_read").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/menu/mark_all_read").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/unread/n1", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(setOf("n1"), runBlocking { repo.readIds().first() })
    }

    @Test
    fun `排序与一键已读菜单内容回调`() {
        var selectedSort: NoticeSortOrder? = null
        var markedAll = false
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticeMenuContent(
                    sortOrder = NoticeSortOrder.NEWEST_FIRST,
                    onSortOrderChange = { selectedSort = it },
                    onMarkAllRead = { markedAll = true },
                )
            }
        }
        compose.onNodeWithTag("notice/menu/sort_oldest").performClick()
        assertEquals(NoticeSortOrder.OLDEST_FIRST, selectedSort)
        compose.onNodeWithTag("notice/menu/mark_all_read").performClick()
        assertEquals(true, markedAll)
    }

    @Test
    fun `空白列表显示空态`() {
        val fake = backend()
        fake.noticesHandler = { _, _ -> TransitOutcome.Ok(Page(emptyList())) }
        setScreen(fake, NoticeReadRepository(InMemoryPreferencesDataStore()))

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/empty").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/empty").assertExists()
        compose.onNodeWithTag("notice/filters").assertExists()
    }

    @Test
    fun `网络错误显示重试并可恢复`() {
        val fake = backend()
        var calls = 0
        fake.noticesHandler = { _, _ ->
            calls++
            if (calls == 1) {
                TransitOutcome.Err(TransitError.Network(message = "离线"))
            } else {
                TransitOutcome.Ok(Page(listOf(notice("n1", "恢复后公告"))))
            }
        }
        setScreen(fake, NoticeReadRepository(InMemoryPreferencesDataStore()))

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("state/retry").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("state/retry").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/card/n1").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/card/n1").assertExists()
    }

    @Test
    fun `数据源不支持公告时显示降级文案且隐藏筛选栏`() {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        setScreen(fake, NoticeReadRepository(InMemoryPreferencesDataStore()))

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("notice/unsupported").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("notice/unsupported").assertExists()
        compose.onNodeWithTag("notice/filters").assertDoesNotExist()
    }

    private fun setScreen(
        fake: FakeBackend,
        repo: NoticeReadRepository,
        onOpenNotice: (Notice) -> Unit = {},
    ) {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                NoticesScreen(
                    viewModel = NoticesViewModel(client(fake), repo, now = { now }),
                    onOpenNotice = onOpenNotice,
                )
            }
        }
    }

    private fun backend(): FakeBackend =
        FakeBackend(fakeManifest(capabilities = setOf(Capability.NOTICES)))

    private fun notice(
        id: String,
        title: String,
        publishedAt: String = "2026-12-05T00:00:00Z",
        scopes: List<NoticeScope> = emptyList(),
    ): Notice = Notice(
        id = id,
        title = title,
        body = "内容 $id",
        publishedAt = Instant.parse(publishedAt),
        scopes = scopes,
    )

    private fun client(backend: FakeBackend): TransitClient = testClient(backend)
}
