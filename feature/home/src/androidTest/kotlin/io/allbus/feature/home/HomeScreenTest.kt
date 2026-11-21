package io.allbus.feature.home

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.database.testing.FakeAlertRuleDao
import io.allbus.core.database.testing.FakeBrowseHistoryDao
import io.allbus.core.database.testing.FakeFavoriteDao
import io.allbus.core.database.testing.FakeSearchHistoryDao
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 新主页 Compose 测试(testTag:home/panel-*、home/more、home/row-*、home/nearby-*、arrival/badge)。
 * Fake DAO + FakeBackend + 直接构造 ViewModel;他机执行(docs/manual-e2e-checklist.md)。
 */
@RunWith(AndroidJUnit4::class)
class HomeScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun viewModel(
        browseDao: FakeBrowseHistoryDao = FakeBrowseHistoryDao(),
        favoriteDao: FakeFavoriteDao = FakeFavoriteDao(),
        backend: FakeBackend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS))),
        location: LocationProvider = NoLocation,
    ): HomeViewModel {
        val history = HistoryRepository(FakeSearchHistoryDao(), browseDao)
        val favorites = FavoriteRepository(favoriteDao)
        runBlocking {
            history.recordBrowseRoute(RouteSummary(RouteId("1"), "1路"))
            history.recordBrowseStop(StopSummary(StopId("s1"), "中心站"))
            favorites.toggleRoute(
                RouteSummary(RouteId("9"), "9路"),
                refStopId = StopId("s1"),
                refDirectionId = DirectionId("0"),
            )
        }
        val client = client(backend)
        val rows = TransitRowRepository(
            client,
            FakeAlertRuleDao(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
        return HomeViewModel(client, history, favorites, location, rows)
    }

    private fun setHomeContent(
        viewModel: HomeViewModel = viewModel(),
        onOpenPanel: (HomePanel) -> Unit = {},
        onNavigateRoute: (String, String) -> Unit = { _, _ -> },
        onNavigateStop: (String) -> Unit = {},
    ) {
        compose.setContent {
            SharedTransitionLayout {
                AnimatedVisibility(visible = true) {
                    AnimatedHomeScreen(
                        onNavigateRoute = onNavigateRoute,
                        onNavigateStop = onNavigateStop,
                        onOpenPanel = onOpenPanel,
                        onSaveAlertRule = { _, _, _ -> },
                        viewModel = viewModel,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this,
                    )
                }
            }
        }
    }

    @Test
    fun panelsShowHistoryFavoritesAndNearbyPlaceholder() {
        setHomeContent()

        compose.onNodeWithTag("home/panel-history").assertIsDisplayed()
        compose.onNodeWithTag("home/panel-favorites").assertIsDisplayed()
        compose.onNodeWithTag("home/panel-nearby").assertIsDisplayed()
        compose.onNodeWithTag("home/row-history-route-1").assertIsDisplayed()
        compose.onNodeWithTag("home/row-favorite-route-9").assertIsDisplayed()
    }

    @Test
    fun moreOpensMatchingPanelDetail() {
        var opened: HomePanel? = null
        setHomeContent(onOpenPanel = { opened = it })

        compose.onNodeWithTag("home/panel-history")
            .onChildren()
            .filterToOne(hasTestTag("home/more"))
            .performClick()

        assertEquals(HomePanel.HISTORY, opened)
    }

    @Test
    fun clickingHistoryRouteNavigates() {
        var navigated: Pair<String, String>? = null
        setHomeContent(onNavigateRoute = { id, name -> navigated = id to name })

        // 行先以骨架出现,等线路详情/提醒规则合并完成后再点
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("1路").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("1路").performClick()
        assertEquals("1" to "1路", navigated)
    }

    @Test
    fun nearbyCardTitleNavigatesToStop() {
        // 附近候选契约:后端 stop_nearby 返回,不再来自收藏/浏览历史
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_NEARBY)))
        backend.nearbyHandler = { _, _ ->
            TransitOutcome.Ok(listOf(StopSummary(StopId("s1"), "中心站", GeoPoint(31.0, 121.0))))
        }
        var navigatedStop: String? = null
        setHomeContent(
            viewModel = viewModel(backend = backend, location = FixedLocation(GeoPoint(31.0, 121.0))),
            onNavigateStop = { id -> navigatedStop = id },
        )

        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithTag("stop/title").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("home/nearby-card")
            .onChildren()
            .filterToOne(hasTestTag("stop/title"))
            .performClick()
        assertEquals("s1", navigatedStop)
    }

    @Test
    fun favoriteRouteRowShowsLiveArrivalBadge() {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { stopId, routeId, _ ->
            TransitOutcome.Ok(
                StopArrivals(
                    stop = StopSummary(stopId, "中心站"),
                    routes = listOf(
                        RouteArrivals(
                            route = RouteSummary(routeId ?: RouteId("9"), "9路"),
                            directionId = DirectionId("0"),
                            arrivals = listOf(Arrival(eta = Eta.In(4), stopsAway = 2)),
                        ),
                    ),
                ),
            )
        }
        setHomeContent(viewModel = viewModel(backend = backend))

        compose.waitUntil(timeoutMillis = 5_000) {
            try {
                compose.onNodeWithTag("arrival/badge").assertIsDisplayed()
                true
            } catch (_: AssertionError) {
                false
            }
        }
    }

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

    private object NoLocation : LocationProvider {
        override suspend fun lastKnownLocation(): GeoPoint? = null
    }

    private class FixedLocation(private val point: GeoPoint) : LocationProvider {
        override suspend fun lastKnownLocation(): GeoPoint = point
    }
}
