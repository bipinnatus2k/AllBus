package io.allbus.feature.routedetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.database.BrowseHistoryDao
import io.allbus.core.database.BrowseHistoryEntity
import io.allbus.core.database.FavoriteDao
import io.allbus.core.database.FavoriteEntity
import io.allbus.core.database.SearchHistoryDao
import io.allbus.core.database.SearchHistoryEntity
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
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
import kotlinx.coroutines.test.advanceTimeBy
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

/**
 * RouteDetailViewModel:方向切换经 flatMapLatest 取消旧轮询(docs/architecture.md §11/§12)。
 * 站序/方向来自 [detail];实时快照按方向注入。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RouteDetailViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `loads detail and polls selected direction`() = runTest(dispatcher) {
        val calls = mutableMapOf<String, Int>()
        val fake = FakeBackend(
            fakeManifest(
                capabilities = setOf(Capability.ROUTE_DETAIL, Capability.ROUTE_REALTIME),
            ).copy(pollHintSeconds = mapOf(Capability.ROUTE_REALTIME to 1)),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.realtimeHandler = { routeId, directionId ->
            calls[directionId.raw] = (calls[directionId.raw] ?: 0) + 1
            TransitOutcome.Ok(realtime(routeId, directionId))
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            savedStateHandle = SavedStateHandle(mapOf("routeId" to "1")),
        )

        try {
            vm.state.test {
                val loaded = awaitUntil { it.detail is TransitOutcome.Ok<*> && it.realtime is Realtime.Ready }
                assertEquals("0", loaded.directionId?.raw)
                assertEquals("0", (loaded.realtime as Realtime.Ready<RouteRealtime>).data.directionId.raw)
                assertTrue(calls.getOrDefault("0", 0) >= 1)
                assertEquals(0, calls.getOrDefault("1", 0))

                vm.switchDirection(DirectionId("1"))
                awaitUntil {
                    it.directionId?.raw == "1" &&
                        (it.realtime as? Realtime.Ready<RouteRealtime>)?.data?.directionId?.raw == "1"
                }
                runCurrent()
                val oldDirectionCalls = calls.getOrDefault("0", 0)
                advanceTimeBy(5_000)
                runCurrent()
                // 旧方向轮询已被 flatMapLatest 取消,不再增长
                assertEquals(oldDirectionCalls, calls.getOrDefault("0", 0))
                assertTrue(calls.getOrDefault("1", 0) >= 1)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `favorite toggles on route detail`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        val favorites = FakeFavoriteDao()
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(favorites, clock = { 7L }),
            savedStateHandle = SavedStateHandle(mapOf("routeId" to "1")),
        )

        try {
            vm.state.test {
                awaitUntil { it.detail is TransitOutcome.Ok<*> }
                vm.toggleFavorite()
                awaitUntil { it.favorite }
                assertNotNull(favorites.items["route:1"])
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

    private fun detail(): RouteDetail = RouteDetail(
        route = RouteSummary(RouteId("1"), "1路"),
        directions = listOf(
            RouteDirection(
                id = DirectionId("0"),
                name = "去程",
                stops = listOf(
                    StopOnRoute(StopId("s1"), "站1", 0),
                    StopOnRoute(StopId("s2"), "站2", 1),
                ),
            ),
            RouteDirection(
                id = DirectionId("1"),
                name = "回程",
                stops = listOf(
                    StopOnRoute(StopId("s2"), "站2", 0),
                    StopOnRoute(StopId("s1"), "站1", 1),
                ),
            ),
        ),
    )

    private fun realtime(routeId: RouteId, directionId: DirectionId): RouteRealtime = RouteRealtime(
        routeId = routeId,
        directionId = directionId,
        vehicles = listOf(
            BusOnRoute(
                vehicleId = VehicleId("v-${directionId.raw}"),
                atStopSeq = 0,
                status = VehicleStatus.MOVING,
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

internal class FakeSearchHistoryDao : SearchHistoryDao {
    val items = mutableListOf<SearchHistoryEntity>()
    private val state = MutableStateFlow<List<SearchHistoryEntity>>(emptyList())
    private var nextId = 1L

    override fun recent(limit: Int): Flow<List<SearchHistoryEntity>> =
        state.map { list -> list.sortedByDescending { it.ts }.take(limit) }

    override suspend fun insert(entry: SearchHistoryEntity) {
        items += entry.copy(id = nextId++)
        state.value = items.toList()
    }

    override suspend fun deleteByRef(kind: String, refId: String?) {
        items.removeAll { it.kind == kind && it.refId == refId }
        state.value = items.toList()
    }

    override suspend fun deleteById(id: Long) {
        items.removeAll { it.id == id }
        state.value = items.toList()
    }

    override suspend fun clear() {
        items.clear()
        state.value = emptyList()
    }
}

internal class FakeBrowseHistoryDao : BrowseHistoryDao {
    val items = mutableListOf<BrowseHistoryEntity>()
    private val state = MutableStateFlow<List<BrowseHistoryEntity>>(emptyList())
    private var nextId = 1L

    override fun recent(limit: Int): Flow<List<BrowseHistoryEntity>> =
        state.map { list -> list.sortedByDescending { it.ts }.take(limit) }

    override fun recentRoutes(limit: Int): Flow<List<BrowseHistoryEntity>> =
        state.map { list -> list.filter { it.kind == "route" }.sortedByDescending { it.ts }.take(limit) }

    override suspend fun insert(entry: BrowseHistoryEntity) {
        items += entry.copy(id = nextId++)
        state.value = items.toList()
    }

    override suspend fun deleteByRef(kind: String, refId: String) {
        items.removeAll { it.kind == kind && it.refId == refId }
        state.value = items.toList()
    }

    override suspend fun deleteById(id: Long) {
        items.removeAll { it.id == id }
        state.value = items.toList()
    }

    override suspend fun clear() {
        items.clear()
        state.value = emptyList()
    }
}

internal class FakeFavoriteDao : FavoriteDao {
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
