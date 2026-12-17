package io.allbus.feature.home

import app.cash.turbine.test
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.database.testing.FakeFavoriteDao
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 「我的关注」批量编辑纯逻辑(工单 11):进入/退出、选择、按段全选/半选、计数口径、删除后剪除。 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoriteSelectionSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun route(refId: String) = FavoriteEntry(type = FavoriteKind.ROUTE, refId = refId, name = refId)
    private fun stop(refId: String) = FavoriteEntry(type = FavoriteKind.STOP, refId = refId, name = refId)

    private val all = listOf(route("B737"), route("M245"), stop("s1"), stop("s2"))

    @Test
    fun `defaults to route segment and browsing mode`() {
        val state = FavoriteEditState(all = all)
        assertEquals(FavoriteSegment.ROUTE, state.segment)
        assertFalse(state.editing)
        assertEquals(listOf("B737", "M245"), state.visible.map { it.refId })
        assertEquals(0, state.selectedCount)
    }

    @Test
    fun `enter edit clears selection and exit edit clears selection`() {
        val picked = FavoriteEditState(all = all).enterEdit().toggle(route("B737"))
        assertTrue(picked.editing)
        assertEquals(1, picked.selectedCount)
        val exited = picked.exitEdit()
        assertFalse(exited.editing)
        assertEquals(0, exited.selectedCount)
        // 再次进入不残留上次选择
        assertEquals(0, exited.enterEdit().selectedCount)
    }

    @Test
    fun `toggle adds and removes single entry`() {
        val state = FavoriteEditState(all = all).enterEdit()
        val on = state.toggle(route("B737"))
        assertEquals(listOf("B737"), on.selectedEntries.map { it.refId })
        val off = on.toggle(route("B737"))
        assertTrue(off.selectedEntries.isEmpty())
        assertFalse(off.allVisibleSelected)
    }

    @Test
    fun `segment switch keeps selections in both segments`() {
        var state = FavoriteEditState(all = all).enterEdit().toggle(route("B737"))
        state = state.selectSegment(FavoriteSegment.STOP)
        assertEquals(listOf("s1", "s2"), state.visible.map { it.refId })
        // 计数口径:总选中(两段合计),不是当前段
        assertEquals(1, state.selectedCount)
        state = state.toggle(stop("s1"))
        assertEquals(2, state.selectedCount)
        // 切回线路段,线路选择仍在
        state = state.selectSegment(FavoriteSegment.ROUTE)
        assertEquals(listOf("B737"), state.visibleSelected.map { it.refId })
        assertEquals(2, state.selectedEntries.size)
    }

    @Test
    fun `select all is per segment with half selected state`() {
        var state = FavoriteEditState(all = all).enterEdit()
        state = state.toggleSelectAllVisible()
        assertTrue(state.allVisibleSelected)
        assertFalse(state.someVisibleSelected)
        assertEquals(2, state.selectedCount)
        // 切到站点段全选(线路段选择保留),再点一次只取消站点段
        state = state.toggle(stop("s1"))
        state = state.selectSegment(FavoriteSegment.STOP)
        state = state.toggleSelectAllVisible()
        assertTrue(state.allVisibleSelected)
        state = state.toggleSelectAllVisible()
        assertFalse(state.allVisibleSelected)
        assertEquals(2, state.selectedCount) // 只剩线路段的全选(2 条)
    }

    @Test
    fun `partial selection reports half selected`() {
        val state = FavoriteEditState(all = all).enterEdit().toggle(route("B737"))
        assertTrue(state.someVisibleSelected)
        assertFalse(state.allVisibleSelected)
    }

    @Test
    fun `empty segment select all is no-op`() {
        val state = FavoriteEditState(all = listOf(stop("s1"))).enterEdit()
        assertEquals(state, state.toggleSelectAllVisible())
        assertFalse(state.allVisibleSelected)
    }

    @Test
    fun `batch delete count equals total selected across segments`() {
        var state = FavoriteEditState(all = all).enterEdit().toggle(route("B737"))
        state = state.selectSegment(FavoriteSegment.STOP).toggle(stop("s2"))
        assertEquals(2, state.selectedCount)
        assertEquals(listOf("B737", "s2"), state.selectedEntries.map { it.refId }.sorted())
        val after = state.afterBatchDelete()
        assertTrue(after.editing)
        assertEquals(0, after.selectedCount)
    }

    @Test
    fun `favorites refresh prunes stale selection keys`() {
        val state = FavoriteEditState(all = all).enterEdit()
            .toggle(route("B737"))
            .toggle(stop("s1"))
        val refreshed = state.onFavoritesChanged(listOf(route("M245"), stop("s2")))
        assertEquals(0, refreshed.selectedCount)
        assertEquals(listOf("M245"), refreshed.visible.map { it.refId })
    }

    @Test
    fun `single delete removes only that entry from selection`() {
        val state = FavoriteEditState(all = all).enterEdit()
            .toggle(route("B737"))
            .toggle(route("M245"))
        val after = state.afterSingleDelete(route("B737"))
        assertEquals(listOf("M245"), after.selectedEntries.map { it.refId })
    }

    @Test
    fun `viewmodel batch delete removes selected and clears selection`() = runTest(dispatcher) {
        var now = 0L
        val repo = FavoriteRepository(FakeFavoriteDao(), clock = { now })
        now = 1L
        repo.toggleRoute(RouteSummary(RouteId("B737"), "B737"))
        now = 2L
        repo.toggleRoute(RouteSummary(RouteId("M245"), "M245"))
        now = 3L
        repo.toggleStop(StopSummary(StopId("s1"), "s1"))
        now = 4L
        repo.toggleStop(StopSummary(StopId("s2"), "s2"))
        advanceUntilIdle()

        val vm = viewModel(repo)
        try {
            vm.editState.test {
                val ready = awaitUntil { it.all.size == 4 }
                assertEquals(FavoriteSegment.ROUTE, ready.segment)
                vm.enterEdit()
                awaitUntil { it.editing && it.all.size == 4 }
                vm.toggle(route("B737"))
                // 切到站点段再选一条,验证总数口径跨段
                vm.selectSegment(FavoriteSegment.STOP)
                vm.toggle(stop("s2"))
                awaitUntil { it.selectedCount == 2 }
                vm.deleteSelected()
                val after = awaitUntil { it.all.size == 2 && it.selectedCount == 0 }
                assertFalse(after.all.any { it.refId == "B737" || it.refId == "s2" })
                assertTrue(after.editing)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            // 测试 scope 自行回收在 finally 的 cancelAndIgnoreRemainingEvents 内完成
        }
    }

    @Test
    fun `viewmodel single delete keeps other selections`() = runTest(dispatcher) {
        var now = 0L
        val repo = FavoriteRepository(FakeFavoriteDao(), clock = { now })
        now = 1L
        repo.toggleRoute(RouteSummary(RouteId("B737"), "B737"))
        now = 2L
        repo.toggleRoute(RouteSummary(RouteId("M245"), "M245"))
        advanceUntilIdle()

        val vm = viewModel(repo)
        try {
            vm.editState.test {
                awaitUntil { it.all.size == 2 }
                vm.enterEdit()
                vm.toggle(route("B737"))
                vm.toggle(route("M245"))
                awaitUntil { it.selectedCount == 2 }
                vm.deleteOne(route("B737"))
                val after = awaitUntil { it.all.size == 1 && it.selectedCount == 1 }
                assertEquals(listOf("M245"), after.selectedEntries.map { it.refId })
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            // 测试 scope 自行回收在 finally 的 cancelAndIgnoreRemainingEvents 内完成
        }
    }

    @Test
    fun `empty favorites report empty segments`() {
        val state = FavoriteEditState(all = emptyList()).enterEdit()
        assertTrue(state.visible.isEmpty())
        assertFalse(state.allVisibleSelected)
        assertFalse(state.someVisibleSelected)
        assertEquals(0, state.selectedCount)
        val stops = state.selectSegment(FavoriteSegment.STOP)
        assertTrue(stops.visible.isEmpty())
    }

    private fun viewModel(repo: FavoriteRepository): FavoriteDetailViewModel {
        val client = io.allbus.core.testing.testClient(
            io.allbus.core.testing.FakeBackend(
                io.allbus.core.testing.fakeManifest(capabilities = setOf(io.allbus.core.model.Capability.STOP_ARRIVALS)),
            ),
        )
        val rows = io.allbus.core.data.TransitRowRepository(
            client,
            io.allbus.core.database.testing.FakeAlertRuleDao(),
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        )
        return FavoriteDetailViewModel(repo, rows, HomePanelPreview(), scope = kotlinx.coroutines.CoroutineScope(dispatcher))
    }

    private suspend fun <T> app.cash.turbine.ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }
}
