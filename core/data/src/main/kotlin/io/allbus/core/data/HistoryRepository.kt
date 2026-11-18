package io.allbus.core.data

import io.allbus.core.database.BrowseHistoryDao
import io.allbus.core.database.BrowseHistoryEntity
import io.allbus.core.database.FavoriteDao
import io.allbus.core.database.FavoriteEntity
import io.allbus.core.database.SearchHistoryDao
import io.allbus.core.database.SearchHistoryEntity
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 搜索历史(搜索页)与浏览历史(主页)拆分存储。 */
class HistoryRepository(
    private val searchDao: SearchHistoryDao,
    private val browseDao: BrowseHistoryDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    fun recentSearches(limit: Int = 30): Flow<List<HistoryEntry>> =
        searchDao.recent(limit).map { list -> list.map { it.toEntry() } }

    fun recentBrowsed(limit: Int = 20): Flow<List<HistoryEntry>> =
        browseDao.recent(limit).map { list -> list.map { it.toEntry() } }

    /** 主页“历史路线”:仅浏览过的线路。 */
    fun recentBrowsedRoutes(limit: Int = 20): Flow<List<HistoryEntry>> =
        browseDao.recentRoutes(limit).map { list -> list.map { it.toEntry() } }

    suspend fun recordSearchQuery(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        searchDao.deleteByRef(HistoryKind.QUERY.raw, q)
        searchDao.insert(SearchHistoryEntity(kind = HistoryKind.QUERY.raw, refId = q, name = q, ts = clock()))
    }

    suspend fun recordSearchRoute(route: RouteSummary) {
        searchDao.deleteByRef(HistoryKind.ROUTE.raw, route.id.raw)
        searchDao.insert(SearchHistoryEntity(kind = HistoryKind.ROUTE.raw, refId = route.id.raw, name = route.name, ts = clock()))
    }

    suspend fun recordSearchStop(stop: StopSummary) {
        searchDao.deleteByRef(HistoryKind.STOP.raw, stop.id.raw)
        searchDao.insert(SearchHistoryEntity(kind = HistoryKind.STOP.raw, refId = stop.id.raw, name = stop.name, ts = clock()))
    }

    suspend fun recordBrowseRoute(route: RouteSummary) {
        browseDao.deleteByRef(HistoryKind.ROUTE.raw, route.id.raw)
        browseDao.insert(BrowseHistoryEntity(kind = HistoryKind.ROUTE.raw, refId = route.id.raw, name = route.name, ts = clock()))
    }

    suspend fun recordBrowseStop(stop: StopSummary) {
        browseDao.deleteByRef(HistoryKind.STOP.raw, stop.id.raw)
        browseDao.insert(BrowseHistoryEntity(kind = HistoryKind.STOP.raw, refId = stop.id.raw, name = stop.name, ts = clock()))
    }

    suspend fun deleteSearchEntry(entry: HistoryEntry) {
        searchDao.deleteById(entry.id)
    }

    suspend fun clearSearchHistory() = searchDao.clear()

    suspend fun deleteBrowseEntry(entry: HistoryEntry) {
        browseDao.deleteById(entry.id)
    }

    suspend fun clearBrowseHistory() = browseDao.clear()

    // 兼容旧调用点(逐步迁移)
    fun recent(limit: Int = 20): Flow<List<HistoryEntry>> = recentBrowsed(limit)
    suspend fun recordRoute(route: RouteSummary) = recordBrowseRoute(route)
    suspend fun recordStop(stop: StopSummary) = recordBrowseStop(stop)
    suspend fun recordQuery(query: String) = recordSearchQuery(query)
    suspend fun clear() = clearBrowseHistory()
}

enum class HistoryKind(val raw: String) {
    ROUTE("route"),
    STOP("stop"),
    QUERY("query"),
    ;

    companion object {
        fun fromRaw(raw: String): HistoryKind =
            entries.firstOrNull { it.raw == raw }
                ?: error("Unknown history kind: $raw")
    }
}

data class HistoryEntry(
    val id: Long = 0,
    val kind: HistoryKind,
    val refId: String?,
    val name: String,
)

private fun SearchHistoryEntity.toEntry() = HistoryEntry(id, HistoryKind.fromRaw(kind), refId, name)

private fun BrowseHistoryEntity.toEntry() = HistoryEntry(id, HistoryKind.fromRaw(kind), refId, name)

/** 收藏(线路/站点)。 */
class FavoriteRepository(private val dao: FavoriteDao, private val clock: () -> Long = { System.currentTimeMillis() }) {

    fun favorites(): Flow<List<FavoriteEntry>> = dao.all().map { list -> list.map { it.toEntry() } }

    fun isFavoriteFlow(key: String): Flow<Boolean> = dao.existsFlow(key)

    suspend fun isFavorite(key: String): Boolean = dao.exists(key)

    suspend fun toggleRoute(route: RouteSummary) {
        val key = routeFavoriteKey(route.id)
        if (dao.exists(key)) {
            dao.delete(FavoriteEntity(key = key, type = "route", refId = route.id.raw, name = route.name, ts = 0))
        } else {
            dao.upsert(FavoriteEntity(key = key, type = "route", refId = route.id.raw, name = route.name, ts = clock()))
        }
    }

    suspend fun toggleStop(stop: StopSummary) {
        val key = stopFavoriteKey(stop.id)
        if (dao.exists(key)) {
            dao.delete(FavoriteEntity(key = key, type = "stop", refId = stop.id.raw, name = stop.name, ts = 0))
        } else {
            dao.upsert(FavoriteEntity(key = key, type = "stop", refId = stop.id.raw, name = stop.name, ts = clock()))
        }
    }
}

data class FavoriteEntry(
    val type: String,
    val refId: String,
    val name: String,
)

private fun FavoriteEntity.toEntry() = FavoriteEntry(type, refId, name)

fun routeFavoriteKey(id: RouteId) = "route:${id.raw}"

fun stopFavoriteKey(id: StopId) = "stop:${id.raw}"
