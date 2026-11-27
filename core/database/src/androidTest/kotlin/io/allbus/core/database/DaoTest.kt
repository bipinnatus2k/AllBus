package io.allbus.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Room DAO 行为(docs/architecture.md §11:DAO androidTest,他机执行)。
 * 内存库 + 单线程;覆盖五个 DAO 的读写与排序语义。
 */
@RunWith(AndroidJUnit4::class)
class DaoTest {

    private lateinit var db: AllBusDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AllBusDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun searchHistory_recent_orders_desc_and_deleteByRef_removes() = runBlocking {
        val dao = db.searchHistoryDao()
        dao.insert(SearchHistoryEntity(kind = "route", refId = "1", name = "1路", ts = 100))
        dao.insert(SearchHistoryEntity(kind = "stop", refId = "s1", name = "中心站", ts = 300))
        dao.insert(SearchHistoryEntity(kind = "query", refId = null, name = "机场", ts = 200))

        assertEquals(listOf("中心站", "机场", "1路"), dao.recent(10).first().map { it.name })
        assertEquals(listOf("中心站"), dao.recent(1).first().map { it.name })

        dao.deleteByRef("stop", "s1", backendId = null, cityId = null)
        assertEquals(listOf("机场", "1路"), dao.recent(10).first().map { it.name })

        dao.clear()
        assertTrue(dao.recent(10).first().isEmpty())
    }

    @Test
    fun favorites_upsert_exists_and_delete() = runBlocking {
        val dao = db.favoriteDao()
        assertFalse(dao.exists("route:1"))

        dao.upsert(FavoriteEntity(key = "route:1", type = "route", refId = "1", name = "1路", ts = 10))
        assertTrue(dao.exists("route:1"))
        assertTrue(dao.existsFlow("route:1").first())
        assertEquals(listOf("1路"), dao.all().first().map { it.name })

        dao.upsert(FavoriteEntity(key = "route:1", type = "route", refId = "1", name = "1路(改名)", ts = 20))
        assertEquals(listOf("1路(改名)"), dao.all().first().map { it.name })

        dao.delete(FavoriteEntity(key = "route:1", type = "route", refId = "1", name = "1路(改名)", ts = 20))
        assertFalse(dao.exists("route:1"))
    }

    @Test
    fun widgetPin_upsert_read_and_delete() = runBlocking {
        val dao = db.widgetPinDao()
        assertNull(dao.byWidgetId(7))

        dao.upsert(WidgetPinEntity(appWidgetId = 7, stopId = "s1", routeId = "1", directionId = "0"))
        assertEquals("s1", dao.byWidgetId(7)?.stopId)
        assertEquals("0", dao.byWidgetId(7)?.directionId)

        dao.delete(7)
        assertNull(dao.byWidgetId(7))
    }

    @Test
    fun alertRules_onlyEnabled_returned_and_upsert_assigns_id() = runBlocking {
        val dao = db.alertRuleDao()
        val enabledId = dao.upsert(AlertRuleEntity(stopId = "s1", routeId = "1", leadMinutes = 5))
        dao.upsert(AlertRuleEntity(stopId = "s2", routeId = null, leadMinutes = 8, enabled = false))
        assertTrue(enabledId > 0)

        assertEquals(listOf("s1"), dao.enabledRules().first().map { it.stopId })
        assertEquals(2, dao.all().first().size)
        assertEquals(5, dao.byId(enabledId)?.leadMinutes)

        val rule = dao.byId(enabledId)!!
        dao.delete(rule)
        assertNull(dao.byId(enabledId))
    }

    @Test
    fun arrivalCache_upsert_replaces_snapshot() = runBlocking {
        val dao = db.arrivalCacheDao()
        assertNull(dao.byKey("s1:1"))

        dao.upsert(ArrivalCacheEntity(stopKey = "s1:1", json = "{}", fetchedAt = 10))
        dao.upsert(ArrivalCacheEntity(stopKey = "s1:1", json = "{\"x\":1}", fetchedAt = 20))

        val cached = dao.byKey("s1:1")
        assertEquals("{\"x\":1}", cached?.json)
        assertEquals(20L, cached?.fetchedAt)
    }
}
