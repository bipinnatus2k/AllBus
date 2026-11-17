package io.allbus.core.data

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

/** 搜索/浏览历史(docs/architecture.md §9)。 */
class HistoryRepository(private val dao: SearchHistoryDao, private val clock: () -> Long = { System.currentTimeMillis() }) {

    fun recent(limit: Int = 20): Flow<List<HistoryEntry>> =
        dao.recent(limit).map { list -> list.map { it.toEntry() } }

    /** 记录一次线路访问(同 ref 先删后插置顶)。 */
    suspend fun recordRoute(route: RouteSummary) {
        dao.deleteByRef("route", route.id.raw)
        dao.insert(SearchHistoryEntity(kind = "route", refId = route.id.raw, name = route.name, ts = clock()))
    }

    suspend fun recordStop(stop: StopSummary) {
        dao.deleteByRef("stop", stop.id.raw)
        dao.insert(SearchHistoryEntity(kind = "stop", refId = stop.id.raw, name = stop.name, ts = clock()))
    }

    suspend fun recordQuery(query: String) {
        // refId 必须与删除键一致,否则同一条查询会无限累积重复行
        dao.deleteByRef("query", query)
        dao.insert(SearchHistoryEntity(kind = "query", refId = query, name = query, ts = clock()))
    }

    suspend fun clear() = dao.clear()
}

data class HistoryEntry(
    val kind: String,
    val refId: String?,
    val name: String,
)

private fun SearchHistoryEntity.toEntry() = HistoryEntry(kind, refId, name)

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
