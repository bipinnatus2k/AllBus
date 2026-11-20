package io.allbus.core.data

import io.allbus.core.database.BrowseHistoryDao
import io.allbus.core.database.BrowseHistoryEntity
import io.allbus.core.database.FavoriteDao
import io.allbus.core.database.FavoriteEntity
import io.allbus.core.database.SearchHistoryDao
import io.allbus.core.database.SearchHistoryEntity
import io.allbus.core.model.DirectionId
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

    /** 主页历史「更多」详情页分页:线路+站点混排(ts 降序)。 */
    suspend fun browsePage(limit: Int, offset: Int): List<HistoryEntry> =
        browseDao.page(limit, offset).map { it.toEntry() }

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

    /** 记录浏览线路;退出详情时带上当前站点/方向,历史行据此展示实时到站(无则 NULL 降级)。 */
    suspend fun recordBrowseRoute(
        route: RouteSummary,
        refStopId: StopId? = null,
        refDirectionId: DirectionId? = null,
    ) {
        browseDao.deleteByRef(HistoryKind.ROUTE.raw, route.id.raw)
        browseDao.insert(
            BrowseHistoryEntity(
                kind = HistoryKind.ROUTE.raw,
                refId = route.id.raw,
                name = route.name,
                ts = clock(),
                refStopId = refStopId?.raw,
                refDirectionId = refDirectionId?.raw,
            ),
        )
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
    val refStopId: StopId? = null,
    val refDirectionId: DirectionId? = null,
)

private fun SearchHistoryEntity.toEntry() = HistoryEntry(id, HistoryKind.fromRaw(kind), refId, name)

private fun BrowseHistoryEntity.toEntry() = HistoryEntry(
    id = id,
    kind = HistoryKind.fromRaw(kind),
    refId = refId,
    name = name,
    refStopId = refStopId?.let(::StopId),
    refDirectionId = refDirectionId?.let(::DirectionId),
)

/** 收藏(线路/站点)。 */
class FavoriteRepository(private val dao: FavoriteDao, private val clock: () -> Long = { System.currentTimeMillis() }) {

    /** 限量取收藏(ts 降序);主页等 dashboard 场景避免全量加载。 */
    fun favorites(limit: Int = 20): Flow<List<FavoriteEntry>> = dao.recent(limit).map { list -> list.map { it.toEntry() } }

    fun allFavorites(): Flow<List<FavoriteEntry>> = dao.all().map { list -> list.map { it.toEntry() } }

    fun isFavoriteFlow(key: String): Flow<Boolean> = dao.existsFlow(key)

    suspend fun isFavorite(key: String): Boolean = dao.exists(key)

    /** 收藏线路;[refStopId]/[refDirectionId] 记录收藏时页面所在站点/方向,供主页实时到站参照。 */
    suspend fun toggleRoute(route: RouteSummary, refStopId: StopId? = null, refDirectionId: DirectionId? = null) {
        val key = routeFavoriteKey(route.id)
        if (dao.exists(key)) {
            dao.delete(FavoriteEntity(key = key, type = FavoriteKind.ROUTE.raw, refId = route.id.raw, name = route.name, ts = 0))
        } else {
            dao.upsert(
                FavoriteEntity(
                    key = key,
                    type = FavoriteKind.ROUTE.raw,
                    refId = route.id.raw,
                    name = route.name,
                    ts = clock(),
                    refStopId = refStopId?.raw,
                    refDirectionId = refDirectionId?.raw,
                ),
            )
        }
    }

    suspend fun toggleStop(stop: StopSummary) {
        val key = stopFavoriteKey(stop.id)
        if (dao.exists(key)) {
            dao.delete(FavoriteEntity(key = key, type = FavoriteKind.STOP.raw, refId = stop.id.raw, name = stop.name, ts = 0))
        } else {
            dao.upsert(FavoriteEntity(key = key, type = FavoriteKind.STOP.raw, refId = stop.id.raw, name = stop.name, ts = clock()))
        }
    }
}

enum class FavoriteKind(val raw: String) {
    ROUTE("route"),
    STOP("stop"),
    ;

    companion object {
        fun fromRaw(raw: String): FavoriteKind =
            entries.firstOrNull { it.raw == raw }
                ?: error("Unknown favorite kind: $raw")
    }
}

data class FavoriteEntry(
    val type: FavoriteKind,
    val refId: String,
    val name: String,
    val refStopId: StopId? = null,
    val refDirectionId: DirectionId? = null,
)

private fun FavoriteEntity.toEntry() = FavoriteEntry(
    type = FavoriteKind.fromRaw(type),
    refId = refId,
    name = name,
    refStopId = refStopId?.let(::StopId),
    refDirectionId = refDirectionId?.let(::DirectionId),
)

fun routeFavoriteKey(id: RouteId) = "${FavoriteKind.ROUTE.raw}:${id.raw}"

fun stopFavoriteKey(id: StopId) = "${FavoriteKind.STOP.raw}:${id.raw}"
