package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.database.testing.FakeBrowseHistoryDao
import io.allbus.core.database.testing.FakeFavoriteDao
import io.allbus.core.database.testing.FakeSearchHistoryDao
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 持久化站点归属(docs/multi-backend.md §10.1)。
 * 最强的一条:**跨站同 raw id 必须并存**,否则"上海的 71 路"会把"北京的 71 路"覆盖掉。
 */
class SitePersistenceSpec {

    private val shanghai = SiteId(BackendId("agg"), "034")
    private val beijing = SiteId(BackendId("agg"), "010")
    private val single = SiteId(BackendId("gtfs.elk"))

    private val route71 = RouteSummary(RouteId("71"), "71路")
    private val stopS1 = StopSummary(StopId("s1"), "中心站")

    // ── 收藏 key ───────────────────────────────────────────────────────────────

    @Test
    fun `收藏key_无site时为空站点段`() {
        assertEquals("route::71", routeFavoriteKey(RouteId("71")))
        assertEquals("stop::s1", stopFavoriteKey(StopId("s1")))
    }

    @Test
    fun `收藏key_含site时区分后端与城市`() {
        assertEquals("route:agg/034:71", routeFavoriteKey(RouteId("71"), shanghai))
        assertEquals("route:agg/010:71", routeFavoriteKey(RouteId("71"), beijing))
        assertEquals("stop:gtfs.elk/:s1", stopFavoriteKey(StopId("s1"), single))
        // 同 id 不同站点必须得到不同 key
        assertTrue(routeFavoriteKey(RouteId("71"), shanghai) != routeFavoriteKey(RouteId("71"), beijing))
    }

    // ── 收藏:跨站并存 ─────────────────────────────────────────────────────────

    @Test
    fun `同一线路在两座城市_可同时收藏`() = runTest {
        val dao = FakeFavoriteDao()
        val repo = FavoriteRepository(dao, clock = { 1L })

        repo.toggleRoute(route71, site = shanghai)
        repo.toggleRoute(route71, site = beijing)

        val all = repo.allFavorites().first()
        assertEquals("两条收藏必须并存", 2, all.size)
        assertEquals(setOf(shanghai, beijing), all.mapNotNull { it.site }.toSet())
    }

    @Test
    fun `取消收藏只影响本城`() = runTest {
        val dao = FakeFavoriteDao()
        val repo = FavoriteRepository(dao, clock = { 1L })
        repo.toggleRoute(route71, site = shanghai)
        repo.toggleRoute(route71, site = beijing)

        repo.toggleRoute(route71, site = shanghai) // 取消上海

        val all = repo.allFavorites().first()
        assertEquals(1, all.size)
        assertEquals(beijing, all.single().site)
    }

    @Test
    fun `isFavorite按站点隔离`() = runTest {
        val repo = FavoriteRepository(FakeFavoriteDao(), clock = { 1L })
        repo.toggleRoute(route71, site = shanghai)
        assertTrue(repo.isFavorite(routeFavoriteKey(RouteId("71"), shanghai)))
        assertFalse("北京那份不存在", repo.isFavorite(routeFavoriteKey(RouteId("71"), beijing)))
    }

    @Test
    fun `收藏写入携带站点两列`() = runTest {
        val dao = FakeFavoriteDao()
        val repo = FavoriteRepository(dao, clock = { 1L })
        repo.toggleRoute(route71, site = shanghai)
        val entity = dao.items.values.single()
        assertEquals("agg", entity.backendId)
        assertEquals("034", entity.cityId)
    }

    @Test
    fun `无站点收藏_两列为null`() = runTest {
        val dao = FakeFavoriteDao()
        val repo = FavoriteRepository(dao, clock = { 1L })
        repo.toggleRoute(route71)
        val entity = dao.items.values.single()
        assertNull(entity.backendId)
        assertNull(entity.cityId)
    }

    // ── 历史:跨站不互相覆盖 ──────────────────────────────────────────────────

    @Test
    fun `搜索历史_同站重复记录只留一条`() = runTest {
        val dao = FakeSearchHistoryDao()
        val repo = HistoryRepository(dao, FakeBrowseHistoryDao(), clock = { 1L })
        repo.recordSearchRoute(route71, shanghai)
        repo.recordSearchRoute(route71, shanghai)
        assertEquals(1, dao.items.size)
    }

    @Test
    fun `搜索历史_跨站同id并存`() = runTest {
        val dao = FakeSearchHistoryDao()
        val repo = HistoryRepository(dao, FakeBrowseHistoryDao(), clock = { 1L })
        repo.recordSearchRoute(route71, shanghai)
        repo.recordSearchRoute(route71, beijing)
        assertEquals("跨站记录不能被 replaceByRef 覆盖", 2, dao.items.size)
        assertEquals(setOf("034", "010"), dao.items.mapNotNull { it.cityId }.toSet())
    }

    @Test
    fun `浏览历史_跨站同id并存`() = runTest {
        val dao = FakeBrowseHistoryDao()
        val repo = HistoryRepository(FakeSearchHistoryDao(), dao, clock = { 1L })
        repo.recordBrowseRoute(route71, site = shanghai)
        repo.recordBrowseRoute(route71, site = beijing)
        assertEquals(2, dao.items.size)
    }

    @Test
    fun `浏览历史读取回填站点`() = runTest {
        val dao = FakeBrowseHistoryDao()
        val repo = HistoryRepository(FakeSearchHistoryDao(), dao, clock = { 1L })
        repo.recordBrowseRoute(route71, refStopId = StopId("s9"), refDirectionId = io.allbus.core.model.DirectionId("d"), site = shanghai)

        val entry = repo.recentBrowsed().first().single()
        assertEquals(shanghai, entry.site)
        assertEquals(StopId("s9"), entry.refStopId)
    }

    @Test
    fun `旧行两列为null_读取为site null`() = runTest {
        val dao = FakeBrowseHistoryDao()
        // 直接落一条旧形态行(模拟迁移后的 v4 数据)
        dao.insert(
            io.allbus.core.database.BrowseHistoryEntity(
                kind = HistoryKind.ROUTE.raw,
                refId = "71",
                name = "71路",
                ts = 1L,
            ),
        )
        val repo = HistoryRepository(FakeSearchHistoryDao(), dao, clock = { 1L })
        val entry = repo.recentBrowsed().first().single()
        assertNull("旧行无出处,由调用方回退主站点", entry.site)
        assertNotNull(entry.refId)
    }

    // ── SiteId 还原 ──────────────────────────────────────────────────────────

    @Test
    fun `SiteId_of_空或null还原为null`() {
        assertNull(SiteId.of(null))
        assertNull(SiteId.of(""))
        assertNull(SiteId.of("  "))
    }

    @Test
    fun `SiteId_of_单城市与带城市`() {
        assertEquals(SiteId(BackendId("a")), SiteId.of("a"))
        assertEquals(SiteId(BackendId("a")), SiteId.of("a", ""))
        assertEquals(SiteId(BackendId("a"), "034"), SiteId.of("a", "034"))
    }
}
