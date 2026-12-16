package io.allbus.feature.home

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 首页 v3 Compose 测试(testTag:home/segmented、home/panel-travel、home/row-favorite-route-*、
 * home/weather-card、home/favorites-detail、home/favorites-empty、home/panel-nearby、home/location-denied)。
 * Fake DAO + FakeBackend + 直接构造 ViewModel;他机执行(docs/manual-e2e-checklist.md)。
 */
@RunWith(AndroidJUnit4::class)
class HomeScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun viewModel(
        favoriteDao: FakeFavoriteDao = FakeFavoriteDao(),
        backend: FakeBackend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS))),
        location: LocationProvider = NoLocation,
        withFavoriteRoute: Boolean = true,
    ): HomeViewModel {
        val history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao())
        val favorites = FavoriteRepository(favoriteDao)
        runBlocking {
            history.recordBrowseRoute(RouteSummary(RouteId("1"), "1路"))
            if (withFavoriteRoute) {
                favorites.toggleRoute(
                    RouteSummary(RouteId("9"), "9路"),
                    refStopId = StopId("s1"),
                    refDirectionId = DirectionId("0"),
                )
            }
        }
        val client = client(backend)
        val rows = TransitRowRepository(
            client,
            FakeAlertRuleDao(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
        return HomeViewModel(client, history, favorites, location, rows, HomePanelPreview())
    }

    private fun setHomeContent(
        viewModel: HomeViewModel = viewModel(),
        onOpenFavorites: () -> Unit = {},
        onOpenWeather: () -> Unit = {},
        onGoSearch: () -> Unit = {},
        onNavigateRoute: (String, String) -> Unit = { _, _ -> },
        onNavigateStop: (String) -> Unit = {},
    ) {
        compose.setContent {
            HomeScreen(
                onNavigateRoute = { id, name, _ -> onNavigateRoute(id, name) },
                onNavigateStop = { id, _ -> onNavigateStop(id) },
                viewModel = viewModel,
                onOpenFavorites = onOpenFavorites,
                onOpenWeather = onOpenWeather,
                onGoSearch = onGoSearch,
            )
        }
    }

    @Test
    fun travelPanelShowsFavoritesAndNoHistoryPanel() {
        setHomeContent()

        compose.onNodeWithTag("home/segmented").assertIsDisplayed()
        compose.onNodeWithTag("home/panel-travel").assertIsDisplayed()
        compose.onNodeWithTag("home/row-favorite-route-9").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithTag("home/panel-history").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun favoritesDetailButtonOpensFavoriteDetail() {
        var opened = false
        setHomeContent(onOpenFavorites = { opened = true })

        compose.onNodeWithTag("home/favorites-detail").performClick()
        assertTrue(opened)
    }

    @Test
    fun weatherCardOpensWeatherScreen() {
        var opened = false
        setHomeContent(onOpenWeather = { opened = true })

        compose.onNodeWithTag("home/weather-card").performClick()
        assertTrue(opened)
    }

    @Test
    fun clickingFavoriteRouteNavigates() {
        var navigated: Pair<String, String>? = null
        setHomeContent(onNavigateRoute = { id, name -> navigated = id to name })

        compose.onNodeWithTag("home/row-favorite-route-9").performClick()
        assertEquals("9" to "9路", navigated)
    }

    @Test
    fun emptyFavoritesShowsStatesCopyAndSearchAction() {
        var goSearch = false
        setHomeContent(
            viewModel = viewModel(withFavoriteRoute = false),
            onGoSearch = { goSearch = true },
        )

        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithTag("home/favorites-empty").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("home/favorites-empty-action").performClick()
        assertTrue(goSearch)
    }

    @Test
    fun switchingToNearbyShowsPermissionState() {
        setHomeContent()

        compose.onNodeWithText("附近").performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithTag("home/location-denied").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("home/location-denied").assertIsDisplayed()
    }

    @Test
    fun favoriteRouteCardShowsDualRealtimeMetrics() {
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
            compose.onAllNodesWithText("4 分钟").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("4 分钟").assertIsDisplayed()
        compose.onNodeWithText("还有 2 站").assertIsDisplayed()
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
}
