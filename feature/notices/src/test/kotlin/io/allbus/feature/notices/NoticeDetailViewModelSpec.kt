package io.allbus.feature.notices

import androidx.lifecycle.viewModelScope
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.NoticeReadRepository
import io.allbus.core.model.Capability
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.Page
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.testClient
import java.time.Instant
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * NoticeDetailViewModel：分页查找/缓存命中/不存在/错误重试/翻页上限/打开即已读/受影响站点名解析与降级。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NoticeDetailViewModelSpec {

    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-12-17T00:00:00Z")

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `分页查找目标公告_命中即停并标记已读`() = runTest(dispatcher) {
        val fake = backend(Capability.NOTICES)
        fake.noticesHandler = { cursor, _ ->
            when (cursor) {
                0 -> TransitOutcome.Ok(Page(listOf(notice("n1"), notice("n2")), nextCursor = 20))
                20 -> TransitOutcome.Ok(Page(listOf(notice("n3")), nextCursor = null))
                else -> TransitOutcome.Ok(Page(emptyList(), nextCursor = null))
            }
        }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticeDetailViewModel(client(fake), repo, noticeId = "n3")

        advanceUntilIdle()
        val content = vm.state.value as NoticeDetailUiState.Content
        assertEquals("n3", content.notice.id)
        assertTrue(content.isRead)
        assertEquals(2, fake.noticesCalls)
        assertEquals(setOf("n3"), repo.readIds().first())
        vm.viewModelScope.cancel()
    }

    @Test
    fun `找不到公告显示空态`() = runTest(dispatcher) {
        val fake = backend(Capability.NOTICES)
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(Page(listOf(notice("n1")), nextCursor = null))
        }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticeDetailViewModel(client(fake), repo, noticeId = "missing")

        advanceUntilIdle()
        assertEquals(NoticeDetailUiState.NotFound, vm.state.value)
        assertEquals(1, fake.noticesCalls)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `加载失败进入错误态_重试后恢复`() = runTest(dispatcher) {
        val fake = backend(Capability.NOTICES)
        var calls = 0
        fake.noticesHandler = { _, _ ->
            calls++
            if (calls == 1) {
                TransitOutcome.Err(TransitError.Network(message = "离线"))
            } else {
                TransitOutcome.Ok(Page(listOf(notice("target")), nextCursor = null))
            }
        }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticeDetailViewModel(client(fake), repo, noticeId = "target")

        advanceUntilIdle()
        assertEquals(NoticeDetailUiState.Error(TransitError.Network(message = "离线")), vm.state.value)
        assertEquals(1, fake.noticesCalls)

        vm.retry()
        advanceUntilIdle()
        assertEquals("target", (vm.state.value as NoticeDetailUiState.Content).notice.id)
        assertEquals(2, fake.noticesCalls)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `翻页达到上限仍找不到按不存在处理`() = runTest(dispatcher) {
        val fake = backend(Capability.NOTICES)
        fake.noticesHandler = { cursor, _ ->
            TransitOutcome.Ok(Page(listOf(notice("other-$cursor")), nextCursor = cursor + 1))
        }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticeDetailViewModel(client(fake), repo, noticeId = "missing")

        advanceUntilIdle()
        assertEquals(NoticeDetailUiState.NotFound, vm.state.value)
        assertEquals(NoticeDetailViewModel.MAX_PAGES, fake.noticesCalls)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `命中缓存时不请求分页_列表页加载写入缓存`() = runTest(dispatcher) {
        val cache = NoticeCache()
        cache.put(listOf(notice("cached")))
        val fake = backend(Capability.NOTICES)
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val detailVm = NoticeDetailViewModel(client(fake), repo, noticeId = "cached", cache = cache)

        advanceUntilIdle()
        val content = detailVm.state.value as NoticeDetailUiState.Content
        assertEquals("cached", content.notice.id)
        assertTrue(content.isRead)
        assertEquals(0, fake.noticesCalls)
        detailVm.viewModelScope.cancel()

        val sharedCache = NoticeCache()
        val listVm = NoticesViewModel(client(fake), repo, now = { now }, cache = sharedCache)
        listVm.onNoticesLoaded(listOf(notice("n9")), reset = true)
        assertEquals("n9", sharedCache.get("n9")?.id)
        listVm.viewModelScope.cancel()
    }

    @Test
    fun `受影响站点名_优先stationDetail解析`() = runTest(dispatcher) {
        val fake = backend(Capability.NOTICES, Capability.STATION_DETAIL)
        val target = notice("n1", stops = setOf("s1"))
        fake.noticesHandler = { _, _ -> TransitOutcome.Ok(Page(listOf(target), nextCursor = null)) }
        fake.stationDetailHandler = { stopId ->
            TransitOutcome.Ok(StationInfo(station = StopSummary(stopId, "科技园②站")))
        }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticeDetailViewModel(client(fake), repo, noticeId = "n1")

        advanceUntilIdle()
        val content = vm.state.value as NoticeDetailUiState.Content
        assertEquals("科技园②站", content.stopNames[StopId("s1")])
        assertEquals(1, fake.stationDetailCalls)
        assertEquals(0, fake.arrivalsCalls)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `受影响站点名_stationDetail未声明时回退到站数据`() = runTest(dispatcher) {
        val fake = backend(Capability.NOTICES, Capability.STOP_ARRIVALS)
        val target = notice("n1", stops = setOf("s1"))
        fake.noticesHandler = { _, _ -> TransitOutcome.Ok(Page(listOf(target), nextCursor = null)) }
        fake.arrivalsHandler = { stopId, _, _ ->
            TransitOutcome.Ok(StopArrivals(stop = StopSummary(stopId, "深大地铁站"), routes = emptyList()))
        }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticeDetailViewModel(client(fake), repo, noticeId = "n1")

        advanceUntilIdle()
        val content = vm.state.value as NoticeDetailUiState.Content
        assertEquals("深大地铁站", content.stopNames[StopId("s1")])
        assertEquals(0, fake.stationDetailCalls)
        assertEquals(1, fake.arrivalsCalls)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `站点名解析全部失败时不阻塞正文_降级保留空映射`() = runTest(dispatcher) {
        val fake = backend(Capability.NOTICES)
        val target = notice("n1", stops = setOf("s1", "s2"))
        fake.noticesHandler = { _, _ -> TransitOutcome.Ok(Page(listOf(target), nextCursor = null)) }
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        val vm = NoticeDetailViewModel(client(fake), repo, noticeId = "n1")

        advanceUntilIdle()
        val content = vm.state.value as NoticeDetailUiState.Content
        assertEquals("n1", content.notice.id)
        assertTrue(content.stopNames.isEmpty())
        vm.viewModelScope.cancel()
    }

    private fun backend(vararg capabilities: Capability): FakeBackend =
        FakeBackend(fakeManifest(capabilities = capabilities.toSet()))

    private fun client(fake: FakeBackend): TransitClient = testClient(fake)

    private fun notice(id: String, stops: Set<String> = emptySet()): Notice = Notice(
        id = id,
        title = "公告 $id",
        body = "内容 $id",
        publishedAt = Instant.parse("2026-12-05T00:00:00Z"),
        scopes = if (stops.isEmpty()) {
            emptyList()
        } else {
            listOf(NoticeScope(stopIds = stops.map(::StopId).toSet()))
        },
    )
}
