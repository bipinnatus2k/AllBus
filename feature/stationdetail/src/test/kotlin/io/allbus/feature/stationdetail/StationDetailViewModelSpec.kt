package io.allbus.feature.stationdetail

import androidx.lifecycle.viewModelScope
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.database.testing.FakeFavoriteDao
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.Page
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** StationDetailViewModel:Realtime 状态映射 + 收藏 + 手动刷新(docs/architecture.md §11/§12)。 */
@OptIn(ExperimentalCoroutinesApi::class)
class StationDetailViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `maps ready arrivals and toggles favorite`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS))
                .copy(pollHintSeconds = mapOf(Capability.STOP_ARRIVALS to 1)),
        )
        fake.arrivalsHandler = { stopId, _, _ ->
            TransitOutcome.Ok(arrivals(stopId))
        }
        val favorites = FakeFavoriteDao()
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(favorites, clock = { 9L }),
            stopId = StopId("s1"),
            routeId = null,
        )

        try {
            vm.state.test {
                val loaded = awaitUntil { it.arrivals is Realtime.Ready }
                val ready = loaded.arrivals as Realtime.Ready<StopArrivals>
                assertEquals("s1", ready.data.stop.id.raw)
                assertEquals("1路", ready.data.routes.single().route.name)

                vm.toggleFavorite()
                awaitUntil { it.favorite }
                assertNotNull(favorites.items["stop::s1"])
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `routeId 参数透传到来站查询`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS))
                .copy(pollHintSeconds = mapOf(Capability.STOP_ARRIVALS to 60)),
        )
        var capturedRouteId: RouteId? = null
        fake.arrivalsHandler = { stopId, routeId, _ ->
            capturedRouteId = routeId
            TransitOutcome.Ok(arrivals(stopId))
        }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            stopId = StopId("s1"),
            routeId = RouteId("r-9"),
        )

        try {
            vm.state.test {
                awaitUntil { it.arrivals is Realtime.Ready }
                assertEquals(RouteId("r-9"), capturedRouteId)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `manual refresh triggers an immediate poll`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS))
                .copy(pollHintSeconds = mapOf(Capability.STOP_ARRIVALS to 60)),
        )
        fake.arrivalsHandler = { stopId, _, _ -> TransitOutcome.Ok(arrivals(stopId)) }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            stopId = StopId("s1"),
            routeId = null,
        )

        try {
            vm.state.test {
                awaitUntil { it.arrivals is Realtime.Ready }
                runCurrent()
                val before = fake.arrivalsCalls
                vm.refresh()
                awaitUntil { fake.arrivalsCalls > before }
                assertTrue(fake.arrivalsCalls > before)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `stationDetail非阻塞加载_到站先可用`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS, Capability.STATION_DETAIL))
                .copy(pollHintSeconds = mapOf(Capability.STOP_ARRIVALS to 60)),
        )
        fake.arrivalsHandler = { stopId, _, _ -> TransitOutcome.Ok(arrivals(stopId)) }
        fake.stationDetailHandler = { stopId ->
            TransitOutcome.Ok(
                StationInfo(
                    station = StopSummary(stopId, "中心站", locationType = io.allbus.core.model.StopLocationType.STATION),
                    platforms = listOf(StopSummary(StopId("p1"), "1站台", platformCode = "A")),
                ),
            )
        }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            stopId = StopId("s1"),
            routeId = null,
        )

        try {
            vm.state.test {
                val loaded = awaitUntil { it.arrivals is Realtime.Ready && it.station != null }
                val ready = loaded.arrivals as Realtime.Ready<StopArrivals>
                assertEquals("s1", ready.data.stop.id.raw)
                assertEquals("中心站", loaded.station!!.station.name)
                assertEquals("A", loaded.station!!.platforms.single().platformCode)
                assertEquals(1, fake.stationDetailCalls)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `stationDetail失败_到站仍可用且无站内区块`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS, Capability.STATION_DETAIL))
                .copy(pollHintSeconds = mapOf(Capability.STOP_ARRIVALS to 60)),
        )
        fake.arrivalsHandler = { stopId, _, _ -> TransitOutcome.Ok(arrivals(stopId)) }
        fake.stationDetailHandler = { TransitOutcome.Err(io.allbus.core.model.TransitError.Empty) }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            stopId = StopId("s1"),
            routeId = null,
        )

        try {
            vm.state.test {
                val loaded = awaitUntil { it.arrivals is Realtime.Ready }
                assertEquals(null, loaded.station)
                assertTrue((loaded.arrivals as Realtime.Ready<StopArrivals>).data.routes.isNotEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `scoped notices 只保留命中当前站点或线路的公告`() = runTest(dispatcher) {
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
                            id = "stop-match",
                            title = "本站迁移",
                            body = "站台东移",
                            scopes = listOf(NoticeScope(stopIds = setOf(StopId("s1")))),
                        ),
                        Notice(
                            id = "route-match",
                            title = "1路公告",
                            body = "",
                            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("1")))),
                        ),
                        Notice(
                            id = "other-stop",
                            title = "别站公告",
                            body = "",
                            scopes = listOf(NoticeScope(stopIds = setOf(StopId("s9")))),
                        ),
                        Notice(id = "global", title = "全局公告", body = ""),
                    ),
                ),
            )
        }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            stopId = StopId("s1"),
            routeId = RouteId("1"),
        )
        try {
            vm.state.test {
                val loaded = awaitUntil { it.arrivals is Realtime.Ready && it.scopedNotices.isNotEmpty() }
                assertEquals(setOf("stop-match", "route-match"), loaded.scopedNotices.map { it.id }.toSet())
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `notices 失败时到站仍就绪且不显示横幅`() = runTest(dispatcher) {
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
        fake.noticesHandler = { _, _ -> TransitOutcome.Err(io.allbus.core.model.TransitError.Network()) }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            stopId = StopId("s1"),
            routeId = null,
        )
        try {
            vm.state.test {
                val loaded = awaitUntil { it.arrivals is Realtime.Ready }
                assertTrue(loaded.scopedNotices.isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `换向在到站方向间循环并更新选中方向`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS))
                .copy(pollHintSeconds = mapOf(Capability.STOP_ARRIVALS to 60)),
        )
        fake.arrivalsHandler = { stopId, _, _ ->
            TransitOutcome.Ok(
                StopArrivals(
                    stop = StopSummary(stopId, "中心站"),
                    routes = listOf(
                        RouteArrivals(
                            route = RouteSummary(RouteId("1"), "1路"),
                            directionId = DirectionId("0"),
                            arrivals = listOf(Arrival(eta = Eta.In(4))),
                        ),
                        RouteArrivals(
                            route = RouteSummary(RouteId("1"), "1路"),
                            directionId = DirectionId("1"),
                            arrivals = listOf(Arrival(eta = Eta.In(9))),
                        ),
                    ),
                ),
            )
        }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            stopId = StopId("s1"),
            routeId = RouteId("1"),
        )
        try {
            vm.state.test {
                awaitUntil { it.arrivals is Realtime.Ready }
                vm.switchDirection()
                awaitUntil { it.selectedDirectionId == DirectionId("0") }
                vm.switchDirection()
                awaitUntil { it.selectedDirectionId == DirectionId("1") }
                vm.switchDirection()
                awaitUntil { it.selectedDirectionId == DirectionId("0") }
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private suspend fun <T> ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    private fun arrivals(stopId: StopId): StopArrivals = StopArrivals(
        stop = StopSummary(stopId, "中心站"),
        routes = listOf(
            RouteArrivals(
                route = RouteSummary(RouteId("1"), "1路"),
                directionId = null,
                arrivals = listOf(
                    Arrival(eta = Eta.In(4), stopsAway = 2),
                ),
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
