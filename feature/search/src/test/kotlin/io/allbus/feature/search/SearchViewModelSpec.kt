package io.allbus.feature.search

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.TransitBackend
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.SearchRepository
import io.allbus.core.data.SiteId
import io.allbus.core.data.TransitClient
import io.allbus.core.database.BrowseHistoryEntity
import io.allbus.core.database.testing.FakeBrowseHistoryDao
import io.allbus.core.database.testing.FakeSearchHistoryDao
import io.allbus.core.model.Capability
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.routeSummary
import io.allbus.core.testing.testClient
import java.time.ZoneId
import java.time.ZonedDateTime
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** SearchViewModel:防抖过滤 + 点击写历史 + 导航事件(docs/architecture.md §11/§12);工单 08 补分段/计数/浏览/错误映射。 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    /** 单城市测试站点(P2:搜索结果与导航都带 site)。 */
    private val site = SiteId(BackendId("fake.backend"))
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 固定时钟:2026-12-17 12:00 Asia/Shanghai,与浏览记录 ts 锚点一致便于断言格式化。 */
    private val nowMillis: Long =
        ZonedDateTime.of(2026, 12, 17, 12, 0, 0, 0, ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
    private val todayMorningMillis: Long =
        ZonedDateTime.of(2026, 12, 17, 8, 12, 0, 0, ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()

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

    @Test
    fun `filter change locally filters without requery and counts stay local`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG, Capability.STOP_SEARCH)),
        )
        // 查询词须同时命中两路(目录按名过滤、站点搜索按名匹配):用「中心」覆盖线路长名与站点名
        fake.catalogHandler = {
            TransitOutcome.Ok(
                listOf(RouteSummary(io.allbus.core.model.RouteId("1"), "1路", longName = "1路 中心枢纽")),
            )
        }
        fake.stopSearchHandler = { TransitOutcome.Ok(listOf(StopSummary(StopId("s1"), "中心站"))) }
        val vm = SearchViewModel(
            SearchRepository(client(fake)),
            HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
        )

        vm.state.test {
            awaitItem()
            vm.onQueryChange("中心")
            advanceTimeBy(250)
            runCurrent()
            var ready = awaitItem()
            while (ready.searching) ready = awaitItem()
            assertEquals(SearchCounts(total = 2, routes = 1, stops = 1), ready.counts)
            assertEquals(2, ready.filteredResults.size)

            val catalogCallsAfterSearch = fake.catalogCalls
            vm.onFilterChange(SearchFilterKind.STOP)
            runCurrent()
            val filtered = awaitItem()
            assertEquals(SearchFilterKind.STOP, filtered.filter)
            assertEquals(1, filtered.filteredResults.size)
            assertTrue(filtered.filteredResults.single() is SearchResultItem.Stop)
            // 分组计数不随分段变(总数口径不变),且不重查后端
            assertEquals(SearchCounts(total = 2, routes = 1, stops = 1), filtered.counts)
            assertEquals(catalogCallsAfterSearch, fake.catalogCalls)
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `recent browsed flows into state with formatted labels`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val browseDao = FakeBrowseHistoryDao()
        browseDao.insert(
            BrowseHistoryEntity(
                kind = "route",
                refId = "r1",
                name = "科技园B737",
                ts = todayMorningMillis,
            ),
        )
        browseDao.insert(
            BrowseHistoryEntity(
                kind = "stop",
                refId = "s1",
                name = "科技园②站",
                ts = todayMorningMillis - 86_400_000L,
            ),
        )
        val vm = SearchViewModel(
            SearchRepository(client(fake)),
            HistoryRepository(FakeSearchHistoryDao(), browseDao),
            clock = { nowMillis },
            zone = zone,
        )

        vm.state.test {
            awaitItem() // stateIn 初始值
            var browsed = awaitItem()
            // 最近在前(ts 降序):今天那条在前
            assertEquals(2, browsed.recentBrowsed.size)
            assertEquals("科技园B737", browsed.recentBrowsed[0].entry.name)
            assertEquals(BrowsedWhen.Today("08:12"), browsed.recentBrowsed[0].whenLabel)
            assertEquals(BrowsedWhen.Yesterday("08:12"), browsed.recentBrowsed[1].whenLabel)
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `empty result maps to showEmpty and retry re-runs query`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        fake.catalogHandler = { TransitOutcome.Ok(emptyList()) }
        val vm = SearchViewModel(
            SearchRepository(client(fake)),
            HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
        )

        vm.state.test {
            awaitItem()
            vm.onQueryChange("不存在")
            advanceTimeBy(250)
            runCurrent()
            var ready = awaitItem()
            while (ready.searching) ready = awaitItem()
            assertTrue(ready.showEmpty)
            assertEquals(null, ready.error)

            val callsBeforeRetry = fake.catalogCalls
            vm.onRetrySearch()
            runCurrent()
            advanceTimeBy(50)
            runCurrent()
            var afterRetry = vm.state.value
            // 重试可能先发 searching 中间态,等最终态
            while (afterRetry.searching) {
                afterRetry = awaitItem()
            }
            assertTrue(fake.catalogCalls > callsBeforeRetry)
            assertTrue(afterRetry.showEmpty)
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `full failure maps to error and partial failure keeps results`() = runTest(dispatcher) {
        // 整页错误:线路与站点两路皆失败且无结果
        val failing = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG, Capability.STOP_SEARCH)),
        )
        failing.catalogHandler = { TransitOutcome.Err(TransitError.Network()) }
        failing.stopSearchHandler = { TransitOutcome.Err(TransitError.Network()) }
        val vmError = SearchViewModel(
            SearchRepository(client(failing)),
            HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
        )
        vmError.state.test {
            awaitItem()
            vmError.onQueryChange("1")
            advanceTimeBy(250)
            runCurrent()
            var ready = awaitItem()
            while (ready.searching) ready = awaitItem()
            assertNotNull(ready.error)
            assertFalse(ready.showEmpty)
            assertTrue(ready.results.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
        vmError.viewModelScope.cancel()

        // 部分失败:线路成功、站点失败 → error 为 null、partialFailure 为 true、结果保留
        val partial = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG, Capability.STOP_SEARCH)),
        )
        partial.catalogHandler = { TransitOutcome.Ok(listOf(routeSummary("1", "1路"))) }
        partial.stopSearchHandler = { TransitOutcome.Err(TransitError.Network()) }
        val vmPartial = SearchViewModel(
            SearchRepository(client(partial)),
            HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
        )
        vmPartial.state.test {
            awaitItem()
            vmPartial.onQueryChange("1")
            advanceTimeBy(250)
            runCurrent()
            var ready = awaitItem()
            while (ready.searching) ready = awaitItem()
            assertEquals(null, ready.error)
            assertTrue(ready.partialFailure)
            assertEquals(1, ready.counts.total)
            assertFalse(ready.showEmpty)
            cancelAndIgnoreRemainingEvents()
        }
        vmPartial.viewModelScope.cancel()
    }

    private fun client(backend: TransitBackend): TransitClient = testClient(backend)
}
