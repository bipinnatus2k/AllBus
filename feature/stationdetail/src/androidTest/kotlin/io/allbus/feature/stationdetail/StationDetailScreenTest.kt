package io.allbus.feature.stationdetail

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AllBusDatabase
import io.allbus.core.designsystem.R as DsR
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.Eta
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.Page
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import java.time.Clock
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * StationDetail 屏 Compose 测试(arrival/card、arrival/badge)。
 * 覆盖 Ready(角标文案)与 Empty(已收班)两种状态壳(他机执行)。
 */
@RunWith(AndroidJUnit4::class)
class StationDetailScreenTest {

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
    fun showsArrivalCardAndBadge() {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        fake.arrivalsHandler = { stopId, _, _ -> TransitOutcome.Ok(arrivals(stopId)) }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(db.favoriteDao()),
            stopId = StopId("s1"),
            routeId = null,
        )

        compose.setContent {
            StationDetailScreen(viewModel = vm, onPinToWidget = { _, _ -> true })
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasTestTag("arrival/card")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("arrival/card").assertIsDisplayed()
        val context = ApplicationProvider.getApplicationContext<Context>()
        compose.onNodeWithText(context.getString(DsR.string.arrival_badge_minutes, 4)).assertIsDisplayed()
        // 摘要卡线路徽章行 + 下一班线路卡徽章各一处
        compose.onAllNodesWithText("1路").assertCountEquals(2)
    }

    @Test
    fun showsEmptyServiceState() {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        fake.arrivalsHandler = { _, _, _ -> TransitOutcome.Err(TransitError.Empty) }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(db.favoriteDao()),
            stopId = StopId("s1"),
            routeId = null,
        )

        compose.setContent {
            StationDetailScreen(viewModel = vm, onPinToWidget = { _, _ -> true })
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText(context.getString(DsR.string.state_empty_service)))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("state/empty").assertIsDisplayed()
    }

    @Test
    fun showsOnlyMatchingScopedNoticeBanner() {
        val fake = FakeBackend(
            fakeManifest(
                capabilities = setOf(
                    Capability.STOP_ARRIVALS,
                    Capability.NOTICES,
                    Capability.NOTICE_SCOPES,
                ),
            ),
        )
        fake.arrivalsHandler = { stopId, _, _ -> TransitOutcome.Ok(arrivals(stopId)) }
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    listOf(
                        Notice(
                            id = "match",
                            title = "本站公告",
                            body = "站台东移",
                            severity = NoticeSeverity.WARNING,
                            scopes = listOf(NoticeScope(stopIds = setOf(StopId("s1")))),
                        ),
                        Notice(
                            id = "other",
                            title = "别站公告",
                            body = "",
                            scopes = listOf(NoticeScope(stopIds = setOf(StopId("s9")))),
                        ),
                    ),
                ),
            )
        }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(db.favoriteDao()),
            stopId = StopId("s1"),
            routeId = null,
        )

        compose.setContent {
            StationDetailScreen(viewModel = vm, onPinToWidget = { _, _ -> true })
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
                    Capability.STOP_ARRIVALS,
                    Capability.NOTICES,
                    Capability.NOTICE_SCOPES,
                ),
            ),
        )
        fake.arrivalsHandler = { stopId, _, _ -> TransitOutcome.Ok(arrivals(stopId)) }
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(Page(listOf(Notice(id = "global", title = "全局公告", body = ""))))
        }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(db.favoriteDao()),
            stopId = StopId("s1"),
            routeId = null,
        )

        compose.setContent {
            StationDetailScreen(viewModel = vm, onPinToWidget = { _, _ -> true })
        }
        compose.waitUntil(5_000) { vm.state.value.arrivals is Realtime.Ready }
        compose.onNodeWithTag("notice/banner").assertDoesNotExist()
    }

    private fun arrivals(stopId: StopId) = StopArrivals(
        stop = StopSummary(stopId, "中心站"),
        routes = listOf(
            RouteArrivals(
                route = RouteSummary(RouteId("1"), "1路"),
                directionId = null,
                arrivals = listOf(Arrival(eta = Eta.In(4), stopsAway = 2)),
            ),
        ),
    )

    private fun client(backend: FakeBackend): TransitClient {
        val clock = Clock.systemUTC()
        val poller = PollEngine(clock)
        val cache = RouteDetailCache(clock)
        val orchestrator = RealtimeOrchestrator(CapabilityResolver(cache), poller, clock)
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
