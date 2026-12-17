package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.database.testing.FakeBrowseHistoryDao
import io.allbus.core.database.testing.FakeFavoriteDao
import io.allbus.core.database.testing.FakeSearchHistoryDao
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryRepositorySpec {

    @Test
    fun `recordQuery 去重_同一查询只保留一行`() = runTest {
        val searchDao = FakeSearchHistoryDao()
        val browseDao = FakeBrowseHistoryDao()
        val repo = HistoryRepository(searchDao, browseDao, clock = { 7L })

        repo.recordSearchQuery("1路")
        repo.recordSearchQuery("1路")

        assertEquals(1, searchDao.items.size)
        assertEquals("query", searchDao.items.single().kind)
        assertEquals("1路", searchDao.items.single().refId)
        assertEquals(0, browseDao.items.size)
    }

    @Test
    fun `toggleRoute 收藏往返_type 经枚举映射`() = runTest {
        val repo = FavoriteRepository(FakeFavoriteDao(), clock = { 7L })
        val route = RouteSummary(RouteId("1"), "1路")

        repo.toggleRoute(route)
        val entry = repo.favorites().first().single()
        assertEquals(FavoriteKind.ROUTE, entry.type)
        assertEquals("1", entry.refId)
        assertNull(entry.refStopId)
        assertNull(entry.refDirectionId)

        repo.toggleRoute(route)
        assertEquals(emptyList<FavoriteEntry>(), repo.favorites().first())
    }

    @Test
    fun `toggleRoute 记录参照站点与方向`() = runTest {
        val repo = FavoriteRepository(FakeFavoriteDao(), clock = { 7L })

        repo.toggleRoute(RouteSummary(RouteId("1"), "1路"), refStopId = StopId("s1"), refDirectionId = DirectionId("0"))
        val entry = repo.favorites().first().single()
        assertEquals(StopId("s1"), entry.refStopId)
        assertEquals(DirectionId("0"), entry.refDirectionId)
    }

    @Test
    fun `recordBrowseRoute 记录退出时的参照站点与方向`() = runTest {
        val repo = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao(), clock = { 7L })
        val route = RouteSummary(RouteId("1"), "1路")

        repo.recordBrowseRoute(route, refStopId = StopId("s1"), refDirectionId = DirectionId("0"))
        val entry = repo.recentBrowsed().first().single()
        assertEquals(HistoryKind.ROUTE, entry.kind)
        assertEquals(StopId("s1"), entry.refStopId)
        assertEquals(DirectionId("0"), entry.refDirectionId)

        // 再次退出覆盖同一线路行,参照站随最后一次选择更新
        repo.recordBrowseRoute(route, refStopId = StopId("s2"), refDirectionId = DirectionId("1"))
        val updated = repo.recentBrowsed().first().single()
        assertEquals(StopId("s2"), updated.refStopId)
        assertEquals(DirectionId("1"), updated.refDirectionId)
    }

    @Test
    fun `favorites 限量取最近`() = runTest {
        val repo = FavoriteRepository(FakeFavoriteDao(), clock = { 7L })
        repeat(5) { i -> repo.toggleStop(StopSummary(StopId("s$i"), "站$i")) }

        assertEquals(3, repo.favorites(limit = 3).first().size)
        assertEquals(5, repo.allFavorites().first().size)
    }

    @Test
    fun `deleteFavorite 用条目自己的站点键删除_跨站同id互不影响`() = runTest {
        val dao = FakeFavoriteDao()
        val repo = FavoriteRepository(dao, clock = { 7L })
        val route = RouteSummary(RouteId("1"), "1路")
        val shanghai = SiteId(BackendId("io.allbus.demo"), "034")
        val beijing = SiteId(BackendId("io.allbus.demo"), "010")
        repo.toggleRoute(route, site = shanghai)
        repo.toggleRoute(route, site = beijing)

        repo.deleteFavorite(repo.allFavorites().first().single { it.site == shanghai })

        assertEquals(listOf(routeFavoriteKey(route.id, beijing)), dao.items.keys.toList())
        assertEquals(listOf(beijing), repo.allFavorites().first().map { it.site })
    }

    @Test
    fun `deleteFavorites 批量删除只保留未选中项`() = runTest {
        val dao = FakeFavoriteDao()
        val repo = FavoriteRepository(dao, clock = { 7L })
        repo.toggleStop(StopSummary(StopId("s1"), "中心站"))
        repo.toggleStop(StopSummary(StopId("s2"), "公园站"))
        repo.toggleRoute(RouteSummary(RouteId("1"), "1路"))

        val removing = repo.allFavorites().first().filter { it.refId != "1" }
        repo.deleteFavorites(removing)

        assertEquals(listOf("1"), repo.allFavorites().first().map { it.refId })
        assertEquals(listOf(FavoriteKind.ROUTE), repo.allFavorites().first().map { it.type })
    }

    @Test
    fun `deleteFavorites 空集合不做任何事`() = runTest {
        val dao = FakeFavoriteDao()
        val repo = FavoriteRepository(dao, clock = { 7L })
        repo.toggleStop(StopSummary(StopId("s1"), "中心站"))

        repo.deleteFavorites(emptyList())

        assertEquals(1, dao.items.size)
    }

    @Test
    fun `recentBrowsed 带浏览时间戳_搜索历史没有时间语义`() = runTest {
        val repo = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao(), clock = { 123L })

        repo.recordBrowseRoute(RouteSummary(RouteId("1"), "1路"))
        repo.recordSearchQuery("1路")

        assertEquals(123L, repo.recentBrowsed().first().single().browsedAt)
        assertNull(repo.recentSearches().first().single().browsedAt)
    }
}
