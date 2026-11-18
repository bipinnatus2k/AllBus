package io.allbus.feature.stationdetail

import androidx.lifecycle.SavedStateHandle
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
import io.allbus.core.database.FavoriteDao
import io.allbus.core.database.FavoriteEntity
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.Eta
import io.allbus.core.model.Realtime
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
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
        val favorites = FakeStopFavoriteDao()
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(favorites, clock = { 9L }),
            savedStateHandle = SavedStateHandle(mapOf("stopId" to "s1")),
        )

        try {
            vm.state.test {
                val loaded = awaitUntil { it.arrivals is Realtime.Ready }
                val ready = loaded.arrivals as Realtime.Ready<StopArrivals>
                assertEquals("s1", ready.data.stop.id.raw)
                assertEquals("1路", ready.data.routes.single().route.name)

                vm.toggleFavorite()
                awaitUntil { it.favorite }
                assertNotNull(favorites.items["stop:s1"])
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `routeId 从 SavedStateHandle 透传到来站查询`() = runTest(dispatcher) {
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
            favorites = FavoriteRepository(FakeStopFavoriteDao()),
            savedStateHandle = SavedStateHandle(mapOf("stopId" to "s1", "routeId" to "r-9")),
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
            favorites = FavoriteRepository(FakeStopFavoriteDao()),
            savedStateHandle = SavedStateHandle(mapOf("stopId" to "s1")),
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

internal class FakeStopFavoriteDao : FavoriteDao {
    val items = mutableMapOf<String, FavoriteEntity>()
    private val state = MutableStateFlow<List<FavoriteEntity>>(emptyList())

    override fun all(): Flow<List<FavoriteEntity>> = state.map { list -> list.sortedByDescending { it.ts } }

    override suspend fun exists(key: String): Boolean = key in items

    override fun existsFlow(key: String): Flow<Boolean> = state.map { list -> list.any { it.key == key } }

    override suspend fun upsert(entry: FavoriteEntity) {
        items[entry.key] = entry
        state.value = items.values.toList()
    }

    override suspend fun delete(entry: FavoriteEntity) {
        items.remove(entry.key)
        state.value = items.values.toList()
    }
}
