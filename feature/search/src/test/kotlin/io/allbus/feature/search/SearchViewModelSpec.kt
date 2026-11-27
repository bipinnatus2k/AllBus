package io.allbus.feature.search

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.TransitBackend
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.SearchRepository
import io.allbus.core.data.SiteId
import io.allbus.core.data.TransitClient
import io.allbus.core.database.testing.FakeBrowseHistoryDao
import io.allbus.core.database.testing.FakeSearchHistoryDao
import io.allbus.core.model.Capability
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.routeSummary
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** SearchViewModel:防抖过滤 + 点击写历史 + 导航事件(docs/architecture.md §11/§12)。 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    /** 单城市测试站点(P2:搜索结果与导航都带 site)。 */
    private val site = SiteId(BackendId("fake.backend"))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `query is debounced then filters catalog`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        fake.catalogHandler = {
            TransitOutcome.Ok(listOf(routeSummary("1", "1路"), routeSummary("10", "10路"), routeSummary("2", "2路")))
        }
        val vm = SearchViewModel(SearchRepository(client(fake)), HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()))

        vm.state.test {
            awaitItem() // stateIn 初始值

            vm.onQueryChange("1")
            runCurrent()
            // 输入值立即回显(不等防抖);查询结果仍为空并显示搜索中
            val typing = awaitItem()
            assertEquals("1", typing.query)
            assertTrue(typing.searching)
            assertTrue(typing.results.isEmpty())

            advanceTimeBy(199)
            runCurrent()
            assertTrue(vm.state.value.results.isEmpty())

            advanceTimeBy(2)
            runCurrent()
            // 中间 searching 态可能被 StateFlow 合并;等待最终结果
            var ready = awaitItem()
            while (ready.searching) ready = awaitItem()
            assertEquals("1", ready.query)
            assertEquals(
                listOf("1路", "10路"),
                ready.results.filterIsInstance<SearchResultItem.Route>().map { it.summary.name },
            )
            assertTrue(!ready.searching)
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `selecting route records history and emits navigation event`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val dao = FakeSearchHistoryDao()
        val vm = SearchViewModel(SearchRepository(client(fake)), HistoryRepository(dao, FakeBrowseHistoryDao(), clock = { 42L }))
        val route = routeSummary("7", "7路")

        vm.events.test {
            vm.onRouteSelected(site, route)
            assertEquals(SearchEvent.NavigateRoute(site, route), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        advanceUntilIdle()

        val recorded = dao.items.single()
        assertEquals("route", recorded.kind)
        assertEquals("7", recorded.refId)
        assertEquals(42L, recorded.ts)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `selecting stop records history and emits navigation event`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_SEARCH)))
        val dao = FakeSearchHistoryDao()
        val vm = SearchViewModel(SearchRepository(client(fake)), HistoryRepository(dao, FakeBrowseHistoryDao(), clock = { 99L }))
        val stop = StopSummary(io.allbus.core.model.StopId("s-7"), "中心站")

        vm.events.test {
            vm.onStopSelected(site, stop)
            assertEquals(SearchEvent.NavigateStop(site, stop), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        advanceUntilIdle()

        val recorded = dao.items.single()
        assertEquals("stop", recorded.kind)
        assertEquals("s-7", recorded.refId)
        assertEquals("中心站", recorded.name)
        assertEquals(99L, recorded.ts)
        vm.viewModelScope.cancel()
    }

    private fun client(backend: TransitBackend): TransitClient {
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
