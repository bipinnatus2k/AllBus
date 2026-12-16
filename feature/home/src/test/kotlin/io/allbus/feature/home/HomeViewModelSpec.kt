package io.allbus.feature.home

import androidx.lifecycle.viewModelScope
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.CoverageSource
import io.allbus.core.backend.Scope
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.RowRealtime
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
import io.allbus.core.model.GeoBounds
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
import io.allbus.core.testing.testClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** HomeViewModel:历史/收藏合并限量、附近定位/回退、收藏线路实时参照(docs/architecture.md §12)。 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `combines history and favorites newest first`() = runTest(dispatcher) {
        var now = 0L
        val history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao(), clock = { now })
        val favorites = FavoriteRepository(FakeFavoriteDao(), clock = { now })
        now = 1L
        history.recordBrowseRoute(RouteSummary(RouteId("1"), "1路"))
        now = 2L
        favorites.toggleStop(StopSummary(StopId("s1"), "中心站"))
        now = 3L
        history.recordBrowseRoute(RouteSummary(RouteId("2"), "2路"))
        now = 4L
        favorites.toggleRoute(RouteSummary(RouteId("9"), "9路"))
        advanceUntilIdle()

        val vm = viewModel(history = history, favorites = favorites, scope = backgroundScope)
        try {
            vm.state.test {
                val state = awaitUntil { it.history.isNotEmpty() && it.favorites.isNotEmpty() }
                assertEquals(listOf("2路", "1路"), state.history.map { it.name })
                assertEquals(listOf("9路", "中心站"), state.favorites.map { it.name })
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `browsed stops appear in history`() = runTest(dispatcher) {
        val history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao(), clock = { 1L })
        history.recordBrowseStop(StopSummary(StopId("s1"), "中心站"))
        advanceUntilIdle()

        val vm = viewModel(history = history, scope = backgroundScope)
        try {
            vm.state.test {
                val state = awaitUntil { it.history.isNotEmpty() }
                val entry = state.history.single()
                assertEquals(HistoryKind.STOP, entry.kind)
                assertEquals("s1", entry.refId)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `favorites preview is capped at five`() = runTest(dispatcher) {
        val favorites = FavoriteRepository(FakeFavoriteDao(), clock = { 1L })
        repeat(25) { i -> favorites.toggleStop(StopSummary(StopId("s$i"), "站$i")) }
        advanceUntilIdle()

        val vm = viewModel(favorites = favorites, scope = backgroundScope)
        try {
            vm.state.test {
                val limited = awaitUntil { it.favorites.size == HOME_PREVIEW_LIMIT }
                assertEquals(HOME_PREVIEW_LIMIT, limited.favorites.size)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `nearby stays empty in fallback mode without location`() = runTest(dispatcher) {
        val vm = viewModel(location = FakeLocationProvider(null), scope = backgroundScope)
        try {
            vm.state.test {
                val state = awaitItem()
                assertEquals(NearbyMode.FALLBACK, state.nearbyMode)
                assertTrue(state.nearby.isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `nearby candidates come from backend stop_nearby`() = runTest(dispatcher) {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS, Capability.STOP_NEARBY)))
        // 工单 06:范围筛选要求覆盖包含定位点(31.24,121.48)
        backend.coverageHandler = BackendCoverage(GeoBounds(121.40, 31.18, 121.55, 31.30), "上海", CoverageSource.DECLARED)
        // 后端契约:stop_nearby 返回距离升序候选;两站都在 2km 内(远站会被距离上限过滤)
        backend.nearbyHandler = { _, _ ->
            TransitOutcome.Ok(
                listOf(
                    StopSummary(StopId("near"), "近站", GeoPoint(31.2405, 121.4805)),
                    StopSummary(StopId("far"), "远站", GeoPoint(31.248, 121.486)),
                ),
            )
        }
        backend.arrivalsHandler = { stopId, _, _ ->
            TransitOutcome.Ok(
                StopArrivals(
                    stop = StopSummary(stopId, stopId.raw),
                    routes = (1..3).map { i ->
                        RouteArrivals(
                            route = RouteSummary(RouteId("r$i"), "${i}路"),
                            arrivals = listOf(Arrival(eta = Eta.In(i), stopsAway = i)),
                        )
                    },
                ),
            )
        }
        val vm = viewModel(backend = backend, location = FakeLocationProvider(GeoPoint(31.24, 121.48)), scope = backgroundScope)
        try {
            vm.state.test {
                val state = awaitUntil { it.nearby.size == 2 && it.nearby.none { n -> n.loading } }
                assertEquals(NearbyMode.LOCATION, state.nearbyMode)
                assertEquals(listOf("near", "far"), state.nearby.map { it.stopId.raw })
                assertTrue(state.nearby.first().distanceMeters!! < state.nearby.last().distanceMeters!!)
                // 附近卡与详情页同源 stopRow:全量线路行,不再截 2 条
                assertEquals(3, state.nearby.first().routes.size)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `nearby empty when backend lacks stop_nearby capability`() = runTest(dispatcher) {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        val vm = viewModel(backend = backend, location = FakeLocationProvider(GeoPoint(31.24, 121.48)), scope = backgroundScope)
        try {
            vm.state.test {
                val state = awaitUntil { it.nearbyMode == NearbyMode.LOCATION && it.nearby.isEmpty() }
                assertTrue(state.nearby.isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `favorite row follows recorded stop and direction`() = runTest(dispatcher) {
        val favorites = FavoriteRepository(FakeFavoriteDao(), clock = { 1L })
        favorites.toggleRoute(RouteSummary(RouteId("1"), "1路"), refStopId = StopId("s1"), refDirectionId = DirectionId("1"))
        favorites.toggleRoute(RouteSummary(RouteId("2"), "2路"))
        advanceUntilIdle()

        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { stopId, routeId, _ ->
            TransitOutcome.Ok(
                StopArrivals(
                    stop = StopSummary(stopId, "中心站"),
                    routes = listOf(
                        RouteArrivals(
                            route = RouteSummary(routeId ?: RouteId("1"), "1路"),
                            directionId = DirectionId("0"),
                            arrivals = listOf(Arrival(eta = Eta.In(9), stopsAway = 5)),
                        ),
                        RouteArrivals(
                            route = RouteSummary(routeId ?: RouteId("1"), "1路"),
                            directionId = DirectionId("1"),
                            arrivals = listOf(Arrival(eta = Eta.In(3), stopsAway = 2)),
                        ),
                    ),
                ),
            )
        }
        val vm = viewModel(favorites = favorites, backend = backend, scope = backgroundScope)
        try {
            val entries = vm.state.first { it.favorites.size == 2 }.favorites
            val recorded = entries.single { it.refId == "1" }
            // 静态流:名称来自条目,参照站/方向随行携带(与网络状态无关)
            vm.observeFavoriteRowStatic(recorded).test {
                val row = awaitItem() as HomeRow.Route
                assertEquals("1路", row.state.routeName)
                assertEquals(StopId("s1"), row.state.refStopId)
                cancelAndIgnoreRemainingEvents()
            }
            // 实时流:按收藏时记录的方向 1 过滤,取到 3 分钟那班
            vm.observeFavoriteRowRealtime(recorded).test {
                val ready = awaitUntil { it is RowRealtime.Ready && it.arrival != null } as RowRealtime.Ready
                assertEquals(Arrival(eta = Eta.In(3), stopsAway = 2), ready.arrival)
                cancelAndIgnoreRemainingEvents()
            }
            val legacy = entries.single { it.refId == "2" }
            // 无参照站的收藏行:实时流空 Ready(暂无实时),不发拉取
            vm.observeFavoriteRowRealtime(legacy).test {
                assertEquals(RowRealtime.Ready(), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `state emissions are recorded into panel preview`() = runTest(dispatcher) {
        val favorites = FavoriteRepository(FakeFavoriteDao(), clock = { 1L })
        favorites.toggleStop(StopSummary(StopId("s1"), "中心站"))
        advanceUntilIdle()

        val preview = HomePanelPreview()
        val vm = viewModel(favorites = favorites, scope = backgroundScope, preview = preview)
        try {
            vm.state.first { it.favorites.isNotEmpty() }
            advanceUntilIdle()
            assertEquals(listOf("中心站"), preview.favorites.map { it.name })
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `initial state is empty`() = runTest(dispatcher) {
        val vm = viewModel(scope = backgroundScope)
        try {
            vm.state.test {
                val state = awaitItem()
                assertTrue(state.history.isEmpty())
                assertTrue(state.favorites.isEmpty())
                assertTrue(state.nearby.isEmpty())
                assertEquals(NearbyMode.FALLBACK, state.nearbyMode)
                assertTrue(state.isFavoritesEmpty)
                assertEquals(0, state.favoriteRouteCount)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `followed lines count excludes stop favorites`() = runTest(dispatcher) {
        val favorites = FavoriteRepository(FakeFavoriteDao(), clock = { 1L })
        favorites.toggleStop(StopSummary(StopId("s1"), "中心站"))
        favorites.toggleRoute(RouteSummary(RouteId("9"), "9路"))
        advanceUntilIdle()

        val vm = viewModel(favorites = favorites, scope = backgroundScope)
        try {
            vm.state.test {
                val state = awaitUntil { it.favorites.size == 2 }
                assertEquals(1, state.favoriteRouteCount)
                assertEquals(listOf("9路"), state.favoriteRoutes.map { it.name })
                assertFalse(state.isFavoritesEmpty)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `location label reuses active backend city display name`() = runTest(dispatcher) {
        val backend = FakeBackend(
            fakeManifest(
                capabilities = setOf(Capability.STOP_ARRIVALS),
                scope = Scope(city = "上海"),
            ),
        )
        val vm = viewModel(backend = backend, scope = backgroundScope)
        try {
            vm.state.test {
                val state = awaitUntil { it.locationLabel != null }
                assertEquals("上海", state.locationLabel)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private fun viewModel(
        history: HistoryRepository = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
        favorites: FavoriteRepository = FavoriteRepository(FakeFavoriteDao()),
        backend: FakeBackend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS))),
        location: LocationProvider = FakeLocationProvider(null),
        scope: CoroutineScope,
        preview: HomePanelPreview = HomePanelPreview(),
    ): HomeViewModel {
        val client = client(backend)
        val rows = TransitRowRepository(client, FakeAlertRuleDao(), scope)
        return HomeViewModel(client, history, favorites, location, rows, preview)
    }

    private fun client(backend: FakeBackend): TransitClient = testClient(backend)

    private suspend fun <T> ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }
}

private class FakeLocationProvider(private val point: GeoPoint?) : LocationProvider {
    override suspend fun lastKnownLocation(): GeoPoint? = point
}
