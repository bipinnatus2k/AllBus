package io.allbus.feature.home

import androidx.paging.PagingConfig
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import androidx.paging.PagingState
import io.allbus.core.backend.CapabilityResolver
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
        assertEquals(1, page1.nextKey)

        val page2 = source.load(LoadParams.Append(key = 1, loadSize = 5, placeholdersEnabled = false)) as LoadResult.Page
        assertEquals(listOf("3", "2", "1"), page2.data.mapNotNull { it.refId })
        assertNull(page2.nextKey)
    }

    @Test
    fun `nearby candidates come from backend stop_nearby`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_NEARBY)))
        backend.nearbyHandler = { _, _ ->
            TransitOutcome.Ok(
                listOf(
                    StopSummary(StopId("b2"), "后端二", routeIds = listOf(RouteId("1"), RouteId("2"))),
                    StopSummary(StopId("b1"), "后端一", GeoPoint(31.0, 121.0), routeIds = listOf(RouteId("3"))),
                ),
            )
        }
        val source = NearbyStopDetailDataSource(client(backend), FakeLocationProvider(GeoPoint(31.24, 121.48)))

        val page1 = source.load(LoadParams.Refresh(key = null, loadSize = 1, placeholdersEnabled = false)) as LoadResult.Page
        assertEquals(listOf("b2"), page1.data.map { it.stopId.raw })
        assertEquals(2, page1.data.single().routeCount)
        assertNull(page1.prevKey)
        assertEquals(1, page1.nextKey)

        val page2 = source.load(LoadParams.Append(key = 1, loadSize = 1, placeholdersEnabled = false)) as LoadResult.Page
        assertEquals(listOf("b1"), page2.data.map { it.stopId.raw })
        assertEquals(1, page2.data.single().routeCount)
        assertTrue(page2.data.single().distanceMeters != null)
        assertNull(page2.nextKey)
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
    fun `refresh key derives page from anchor`() = runTest {
        val history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao())
        val source = HistoryDetailDataSource(history)
        val state = PagingState<Int, io.allbus.core.data.HistoryEntry>(
            pages = emptyList(),
            anchorPosition = DETAIL_PAGE_SIZE + 7,
            config = PagingConfig(pageSize = DETAIL_PAGE_SIZE),
            leadingPlaceholderCount = 0,
        )
        assertEquals(1, source.getRefreshKey(state))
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
