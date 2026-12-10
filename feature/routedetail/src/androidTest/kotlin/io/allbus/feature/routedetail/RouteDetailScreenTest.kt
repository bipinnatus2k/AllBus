package io.allbus.feature.routedetail

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AllBusDatabase
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.Page
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import java.time.Clock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RouteDetail 屏 Compose 测试(testTag: route/timeline、direction/switcher)。
 * 方向切换经 UI 点击(换向钮) → VM 状态切换 → 站点表重绘(他机执行)。
 */
@RunWith(AndroidJUnit4::class)
class RouteDetailScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: AllBusDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AllBusDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun showsTimelineAndSwitchesDirection() {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL, Capability.ROUTE_REALTIME)),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.realtimeHandler = { routeId, directionId ->
            TransitOutcome.Ok(RouteRealtime(routeId, directionId, emptyList()))
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(db.searchHistoryDao(), db.browseHistoryDao()),
            favorites = FavoriteRepository(db.favoriteDao()),
            routeId = RouteId("1"),
        )

        compose.setContent {
            RouteDetailScreen(
                onNavigateStop = { _, _ -> },
                onPinToWidget = { _, _ -> true },
                onSaveAlertRule = { _, _, _, _ -> },
                viewModel = vm,
            )
        }

        compose.waitUntil(5_000) { vm.state.value.detail is TransitOutcome.Ok<*> }
        compose.onNodeWithTag("direction/switcher").assertIsDisplayed()
        compose.onNodeWithTag("route/timeline").assertIsDisplayed()
        // 线路图站名为竖排分块,整串文本以站点列的 contentDescription 暴露
        compose.onNodeWithContentDescription("去程站1").assertIsDisplayed()

        // RouteMeta 换向钮(内容描述=换向)切换到另一方向
        compose.onNodeWithContentDescription("换向").performClick()
        compose.waitUntil(5_000) { vm.state.value.directionId?.raw == "1" }
        compose.waitUntil(5_000) {
            compose
                .onAllNodes(androidx.compose.ui.test.hasContentDescription("回程站1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertEquals(DirectionId("1"), vm.state.value.directionId)
    }

    @Test
    fun showsOnlyMatchingScopedNoticeBanner() {
        val fake = FakeBackend(
            fakeManifest(
                capabilities = setOf(
                    Capability.ROUTE_DETAIL,
                    Capability.ROUTE_REALTIME,
                    Capability.NOTICES,
                    Capability.NOTICE_SCOPES,
                ),
            ),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.realtimeHandler = { routeId, directionId ->
            TransitOutcome.Ok(RouteRealtime(routeId, directionId, emptyList()))
        }
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    listOf(
                        Notice(
                            id = "match",
                            title = "1路绕行",
                            body = "施工",
                            severity = NoticeSeverity.SEVERE,
                            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("1")))),
                        ),
                        Notice(
                            id = "other",
                            title = "2路公告",
                            body = "",
                            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("2")))),
                        ),
                    ),
                ),
            )
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(db.searchHistoryDao(), db.browseHistoryDao()),
            favorites = FavoriteRepository(db.favoriteDao()),
            routeId = RouteId("1"),
        )

        compose.setContent {
            RouteDetailScreen(
                onNavigateStop = { _, _ -> },
                onPinToWidget = { _, _ -> true },
                onSaveAlertRule = { _, _, _, _ -> },
                viewModel = vm,
            )
        }

        compose.waitUntil(5_000) { vm.state.value.scopedNotices.isNotEmpty() }
        compose.onNodeWithTag("notice/banner").assertIsDisplayed()
        compose.onNodeWithTag("notice/banner/match").assertIsDisplayed()
        compose.onNodeWithTag("notice/banner/other").assertDoesNotExist()
    }

    @Test
    fun hidesBannerWhenNoScopedNoticeMatches() {
        val fake = FakeBackend(
            fakeManifest(
                capabilities = setOf(
                    Capability.ROUTE_DETAIL,
                    Capability.ROUTE_REALTIME,
                    Capability.NOTICES,
                    Capability.NOTICE_SCOPES,
                ),
            ),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.realtimeHandler = { routeId, directionId ->
            TransitOutcome.Ok(RouteRealtime(routeId, directionId, emptyList()))
        }
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(Page(listOf(Notice(id = "global", title = "全局公告", body = ""))))
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(db.searchHistoryDao(), db.browseHistoryDao()),
            favorites = FavoriteRepository(db.favoriteDao()),
            routeId = RouteId("1"),
        )

        compose.setContent {
            RouteDetailScreen(
                onNavigateStop = { _, _ -> },
                onPinToWidget = { _, _ -> true },
                onSaveAlertRule = { _, _, _, _ -> },
                viewModel = vm,
            )
        }

        compose.waitUntil(5_000) {
            vm.state.value.detail is TransitOutcome.Ok<*> &&
                vm.state.value.realtime is io.allbus.core.model.Realtime.Ready
        }
        compose.onNodeWithTag("notice/banner").assertDoesNotExist()
    }

    private fun detail() = RouteDetail(
        route = RouteSummary(RouteId("1"), "1路"),
        directions = listOf(
            RouteDirection(
                id = DirectionId("0"),
                name = "去程",
                stops = listOf(
                    StopOnRoute(StopId("a"), "去程站1", 0),
                    StopOnRoute(StopId("b"), "去程站2", 1),
                ),
            ),
            RouteDirection(
                id = DirectionId("1"),
                name = "回程",
                stops = listOf(
                    StopOnRoute(StopId("b"), "回程站1", 0),
                ),
            ),
        ),
    )

    private fun client(backend: FakeBackend): TransitClient {
        val clock = Clock.systemUTC()
        val poller = PollEngine(clock)
        val cache = io.allbus.core.backend.RouteDetailCache(clock)
        val orchestrator = RealtimeOrchestrator(io.allbus.core.backend.CapabilityResolver(cache), poller, clock)
        return TransitClient(
            registry = BackendRegistry(listOf(backend)),
            orchestrator = orchestrator,
            detailCache = cache,
            poller = poller,
            selector = BackendSelector { null },
            clock = clock,
        )
    }
}
