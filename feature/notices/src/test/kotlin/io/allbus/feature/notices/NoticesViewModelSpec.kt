package io.allbus.feature.notices

import androidx.lifecycle.viewModelScope
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.NoticeReadRepository
import io.allbus.core.model.Capability
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.testClient
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * NoticesViewModel:已读流合并、未读计数、未读置顶分组、升降序、作用域筛选、一键已读、分页累积/重置。
 * 使用真实 [NoticeReadRepository] + 内存 DataStore;分页页经 [NoticesViewModel.onNoticesLoaded] 注入
 * (分页源本身的刷新/追加回调由 NoticePagingSourceSpec 覆盖)。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NoticesViewModelSpec {

    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-12-17T00:00:00Z")

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `已读流合并_未读计数与未读置顶分组随已读更新`() = runTest(dispatcher) {
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore(), clock = { 1_000L })
        val vm = NoticesViewModel(client(), repo, now = { now })
        val n1 = notice("n1", "2026-12-01T00:00:00Z")
        val n2 = notice("n2", "2026-12-02T00:00:00Z")

        vm.onNoticesLoaded(listOf(n1, n2), reset = true)
        advanceUntilIdle()
        assertEquals(2, vm.unreadCount.value)
        assertEquals(listOf("n2", "n1"), itemIds(vm))

        vm.markRead("n1")
        advanceUntilIdle()
        assertEquals(setOf("n1"), vm.readIds.value)
        assertEquals(1, vm.unreadCount.value)
        assertEquals(listOf("header:UNREAD:1", "n2", "header:READ:1", "n1"), rowKeys(vm))

        vm.markAllRead()
        advanceUntilIdle()
        assertEquals(0, vm.unreadCount.value)
        assertEquals(setOf("n1", "n2"), vm.readIds.value)
        // 全部已读后合并为单流:无组头,组内仍按发布时间倒序
        assertEquals(listOf("n2", "n1"), rowKeys(vm))
        vm.viewModelScope.cancel()
    }

    @Test
    fun `作用域筛选分段与升降序驱动列表行`() = runTest(dispatcher) {
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticesViewModel(client(), repo, now = { now })
        val routeOld = notice("route-old", "2026-12-01T00:00:00Z", route = "B737")
        val routeNew = notice("route-new", "2026-12-05T00:00:00Z", route = "B737")
        val stop = notice("stop", "2026-12-03T00:00:00Z", stop = "s1")
        val global = notice("global", "2026-12-04T00:00:00Z")

        vm.onNoticesLoaded(listOf(routeOld, routeNew, stop, global), reset = true)
        advanceUntilIdle()
        assertEquals(NoticeScopeFilter.ALL, vm.scopeFilter.value)
        assertEquals(NoticeSortOrder.NEWEST_FIRST, vm.sortOrder.value)
        assertEquals(listOf("route-new", "global", "stop", "route-old"), itemIds(vm))

        vm.setScopeFilter(NoticeScopeFilter.ROUTE)
        advanceUntilIdle()
        assertEquals(listOf("route-new", "route-old"), itemIds(vm))
        assertEquals(2, vm.unreadCount.value)

        vm.setScopeFilter(NoticeScopeFilter.STOP)
        advanceUntilIdle()
        assertEquals(listOf("stop"), itemIds(vm))
        assertEquals(1, vm.unreadCount.value)

        vm.setScopeFilter(NoticeScopeFilter.ALL)
        vm.setSortOrder(NoticeSortOrder.OLDEST_FIRST)
        advanceUntilIdle()
        assertEquals(listOf("route-old", "stop", "global", "route-new"), itemIds(vm))
        vm.viewModelScope.cancel()
    }

    @Test
    fun `分页页累积追加去重且刷新时重置`() = runTest(dispatcher) {
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticesViewModel(client(), repo, now = { now })
        val first = notice("n1", "2026-12-01T00:00:00Z")
        val updated = first.copy(title = "更新后的标题")
        val second = notice("n2", "2026-12-02T00:00:00Z")

        vm.onNoticesLoaded(listOf(first), reset = true)
        vm.onNoticesLoaded(listOf(second, updated), reset = false)
        advanceUntilIdle()
        assertEquals(listOf("n2", "n1"), itemIds(vm))
        val n1 = (vm.rows.value.first { it is NoticeListRow.NoticeItem && it.notice.id == "n1" } as NoticeListRow.NoticeItem)
        assertEquals("更新后的标题", n1.notice.title)

        vm.onNoticesLoaded(listOf(third()), reset = true)
        advanceUntilIdle()
        assertEquals(listOf("n3"), itemIds(vm))
        vm.viewModelScope.cancel()
    }

    @Test
    fun `列表行携带类型标签_待生效与普通运营公告分别判定`() = runTest(dispatcher) {
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticesViewModel(client(), repo, now = { now })
        vm.onNoticesLoaded(
            listOf(
                notice("upcoming", "2026-12-04T00:00:00Z").copy(
                    activePeriods = listOf(
                        io.allbus.core.model.TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null),
                    ),
                ),
                notice("operational", "2026-12-03T00:00:00Z", route = "1"),
            ),
            reset = true,
        )
        advanceUntilIdle()
        val types = vm.rows.value.filterIsInstance<NoticeListRow.NoticeItem>().associate { it.notice.id to it.type }
        assertEquals(NoticeType.UPCOMING, types["upcoming"])
        assertEquals(NoticeType.OPERATIONAL, types["operational"])
        vm.viewModelScope.cancel()
    }

    private fun notice(
        id: String,
        publishedAt: String,
        route: String? = null,
        stop: String? = null,
    ): Notice = Notice(
        id = id,
        title = "公告 $id",
        body = "内容 $id",
        publishedAt = Instant.parse(publishedAt),
        scopes = listOfNotNull(
            route?.let { NoticeScope(routeIds = setOf(RouteId(it))) },
            stop?.let { NoticeScope(stopIds = setOf(StopId(it))) },
        ),
    )

    private fun third(): Notice = Notice(
        id = "n3",
        title = "公告 n3",
        body = "内容",
        publishedAt = Instant.parse("2026-12-06T00:00:00Z"),
    )

    private fun itemIds(vm: NoticesViewModel): List<String> =
        vm.rows.value.filterIsInstance<NoticeListRow.NoticeItem>().map { it.notice.id }

    private fun rowKeys(vm: NoticesViewModel): List<String> = vm.rows.value.map { row ->
        when (row) {
            is NoticeListRow.GroupHeader -> "header:${row.group.name}:${row.count}"
            is NoticeListRow.NoticeItem -> row.notice.id
        }
    }

    private fun client(): TransitClient =
        testClient(FakeBackend(fakeManifest(capabilities = setOf(Capability.NOTICES))))
}
