package io.allbus.feature.home

import androidx.paging.PagingConfig
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import androidx.paging.PagingState
import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.CoverageSource
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.database.testing.FakeBrowseHistoryDao
import io.allbus.core.database.testing.FakeSearchHistoryDao
import io.allbus.core.model.Capability
import io.allbus.core.model.GeoBounds
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import java.time.Clock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 详情页分页源:历史线路+站点混排;附近候选 = 后端 stop_nearby(定位点、距离/线路数)。 */
class HomeDetailPagingSpec {

    @Test
    fun `history pages routes and stops together newest first`() = runTest {
        var now = 0L
        val history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao(), clock = { now })
        repeat(7) { i ->
            now = (i + 1).toLong()
            history.recordBrowseRoute(RouteSummary(RouteId("${i + 1}"), "${i + 1}路"))
        }
        now = 100L
        history.recordBrowseStop(StopSummary(StopId("s1"), "中心站"))

        val source = HistoryDetailDataSource(history)

        val page1 = source.load(LoadParams.Refresh(key = null, loadSize = 5, placeholdersEnabled = false)) as LoadResult.Page
        assertEquals(listOf("s1", "7", "6", "5", "4"), page1.data.mapNotNull { it.refId })
        assertNull(page1.prevKey)
        assertEquals(5, page1.nextKey)

        val page2 = source.load(LoadParams.Append(key = 5, loadSize = 5, placeholdersEnabled = false)) as LoadResult.Page
        assertEquals(listOf("3", "2", "1"), page2.data.mapNotNull { it.refId })
        assertNull(page2.nextKey)
    }

    /**
     * 真实事故回归:Paging 首载 initialLoadSize = 3×pageSize,append 用 pageSize;
     * 页号 × loadSize 的旧切片会在 append 时重载已载区间 → LazyColumn 重复 key 崩溃。
     * key = 行偏移后首载/追加区间必须互斥。
     */
    @Test
    fun `append after oversized initial load does not reload loaded rows`() = runTest {
        var now = 0L
        val history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao(), clock = { now })
        repeat(30) { i ->
            now = (i + 1).toLong()
            history.recordBrowseRoute(RouteSummary(RouteId("${i + 1}"), "${i + 1}路"))
        }
        val source = HistoryDetailDataSource(history)

        val page1 = source.load(LoadParams.Refresh(key = null, loadSize = 15, placeholdersEnabled = false)) as LoadResult.Page
        assertEquals(15, page1.data.size)
        assertEquals(15, page1.nextKey)

        val page2 = source.load(LoadParams.Append(key = page1.nextKey!!, loadSize = 5, placeholdersEnabled = false)) as LoadResult.Page
        val seen = page1.data.mapNotNull { it.refId }.toSet()
        assertTrue(seen.intersect(page2.data.mapNotNull { it.refId }.toSet()).isEmpty())
        assertEquals(20, page2.nextKey)
    }

    @Test
    fun `nearby candidates come from backend stop_nearby`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_NEARBY)))
        // 工单 06/07:覆盖声明(含定位点)+ 2km 内带坐标的站(无坐标与超限会被过滤)
        backend.coverageHandler = BackendCoverage(GeoBounds(121.40, 31.18, 121.55, 31.30), "上海", CoverageSource.DECLARED)
        backend.nearbyHandler = { _, _ ->
            TransitOutcome.Ok(
                listOf(
                    // b2 离定位点更近(1.1km),b1 就在定位点(0m):距离升序 b1 在前
                    StopSummary(StopId("b1"), "后端一", GeoPoint(31.24, 121.48), routeIds = listOf(RouteId("3"))),
                    StopSummary(StopId("b2"), "后端二", GeoPoint(31.25, 121.47), routeIds = listOf(RouteId("1"), RouteId("2"))),
                ),
            )
        }
        val source = NearbyStopDetailDataSource(client(backend), FakeLocationProvider(GeoPoint(31.24, 121.48)))

        val page1 = source.load(LoadParams.Refresh(key = null, loadSize = 1, placeholdersEnabled = false)) as LoadResult.Page
        assertEquals(listOf("b1"), page1.data.map { it.stopId.raw })
        assertEquals(1, page1.data.single().routeCount)
        assertNull(page1.prevKey)
        assertEquals(1, page1.nextKey)

        val page2 = source.load(LoadParams.Append(key = page1.nextKey!!, loadSize = 1, placeholdersEnabled = false)) as LoadResult.Page
        assertEquals(listOf("b2"), page2.data.map { it.stopId.raw })
        assertEquals(2, page2.data.single().routeCount)
        assertTrue(page2.data.single().distanceMeters != null)
        assertNull(page2.nextKey)
    }

    /** 附近详情即事故现场(裸 stopId 作 key):首载 3×pageSize 后 append 不得重叠。 */
    @Test
    fun `nearby append after oversized initial load does not reload loaded rows`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_NEARBY)))
        backend.coverageHandler = BackendCoverage(GeoBounds(121.40, 31.18, 121.55, 31.30), "上海", CoverageSource.DECLARED)
        backend.nearbyHandler = { _, _ ->
            // 30 站全部带坐标且在 2km 内(0.0001 度 ≈ 11m 步进)
            TransitOutcome.Ok((1..30).map { StopSummary(StopId("b$it"), "站$it", GeoPoint(31.24 + it * 0.0001, 121.48)) })
        }
        val source = NearbyStopDetailDataSource(client(backend), FakeLocationProvider(GeoPoint(31.24, 121.48)))

        val page1 = source.load(LoadParams.Refresh(key = null, loadSize = 15, placeholdersEnabled = false)) as LoadResult.Page
        assertEquals(15, page1.data.size)
        assertEquals(15, page1.nextKey)

        val page2 = source.load(LoadParams.Append(key = page1.nextKey!!, loadSize = 5, placeholdersEnabled = false)) as LoadResult.Page
        val seen = page1.data.map { it.stopId.raw }.toSet()
        assertTrue(seen.intersect(page2.data.map { it.stopId.raw }.toSet()).isEmpty())
        assertEquals(20, page2.nextKey)
    }

    @Test
    fun `nearby candidates empty without location`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_NEARBY)))
        backend.nearbyHandler = { _, _ -> TransitOutcome.Ok(listOf(StopSummary(StopId("b1"), "后端一"))) }
        val source = NearbyStopDetailDataSource(client(backend), FakeLocationProvider(null))

        val page = source.load(LoadParams.Refresh(key = null, loadSize = 5, placeholdersEnabled = false)) as LoadResult.Page
        assertTrue(page.data.isEmpty())
        assertNull(page.nextKey)
    }

    @Test
    fun `refresh key rounds anchor down to row-offset page boundary`() = runTest {
        val history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao())
        val source = HistoryDetailDataSource(history)
        val state = PagingState<Int, io.allbus.core.data.HistoryEntry>(
            pages = emptyList(),
            anchorPosition = DETAIL_PAGE_SIZE + 7,
            config = PagingConfig(pageSize = DETAIL_PAGE_SIZE),
            leadingPlaceholderCount = 0,
        )
        assertEquals(DETAIL_PAGE_SIZE, source.getRefreshKey(state))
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

    private class FakeLocationProvider(private val point: GeoPoint?) : LocationProvider {
        override suspend fun lastKnownLocation(): GeoPoint? = point
    }
}
