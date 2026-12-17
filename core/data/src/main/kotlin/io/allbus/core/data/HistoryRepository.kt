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

    /** 主页历史「更多」详情页分页:线路+站点混排(ts 降序)。 */
    suspend fun browsePage(limit: Int, offset: Int): List<HistoryEntry> =
        browseDao.page(limit, offset).map { it.toEntry() }

    suspend fun recordSearchQuery(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        searchDao.replaceByRef(SearchHistoryEntity(kind = HistoryKind.QUERY.raw, refId = q, name = q, ts = clock()))
    }

    suspend fun recordSearchRoute(route: RouteSummary, site: SiteId? = null) {
        searchDao.replaceByRef(
            SearchHistoryEntity(
                kind = HistoryKind.ROUTE.raw,
                refId = route.id.raw,
                name = route.name,
                ts = clock(),
                backendId = site?.backendId?.raw,
                cityId = site?.cityId,
            ),
        )
    }

    suspend fun recordSearchStop(stop: StopSummary, site: SiteId? = null) {
        searchDao.replaceByRef(
            SearchHistoryEntity(
                kind = HistoryKind.STOP.raw,
                refId = stop.id.raw,
                name = stop.name,
                ts = clock(),
                backendId = site?.backendId?.raw,
                cityId = site?.cityId,
            ),
        )
    }

    /** 记录浏览线路;退出详情时带上当前站点/方向,历史行据此展示实时到站(无则 NULL 降级)。 */
    suspend fun recordBrowseRoute(
        route: RouteSummary,
        refStopId: StopId? = null,
        refDirectionId: DirectionId? = null,
        site: SiteId? = null,
    ) {
        browseDao.replaceByRef(
            BrowseHistoryEntity(
                kind = HistoryKind.ROUTE.raw,
                refId = route.id.raw,
                name = route.name,
                ts = clock(),
                refStopId = refStopId?.raw,
                refDirectionId = refDirectionId?.raw,
                backendId = site?.backendId?.raw,
                cityId = site?.cityId,
            ),
        )
    }

    /** 记录浏览站点(站点条目进历史/收藏详情的唯一写入路径)。 */
    suspend fun recordBrowseStop(stop: StopSummary, site: SiteId? = null) {
        browseDao.replaceByRef(
            BrowseHistoryEntity(
                kind = HistoryKind.STOP.raw,
                refId = stop.id.raw,
                name = stop.name,
                ts = clock(),
                backendId = site?.backendId?.raw,
                cityId = site?.cityId,
            ),
        )
    }

    suspend fun deleteSearchEntry(entry: HistoryEntry) {
        searchDao.deleteById(entry.id)
    }

    suspend fun clearSearchHistory() = searchDao.clear()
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
    /** 来源站点;null = 旧行(P1 之前写入),读取时解析到主站点(docs §10.1)。 */
    val site: SiteId? = null,
    /** 浏览时间戳(搜索页「最近浏览」展示);搜索历史没有时间语义,为 null。 */
    val browsedAt: Long? = null,
)

private fun SearchHistoryEntity.toEntry() = HistoryEntry(
    id = id,
    kind = HistoryKind.fromRaw(kind),
    refId = refId,
    name = name,
    site = SiteId.of(backendId, cityId),
)

private fun BrowseHistoryEntity.toEntry() = HistoryEntry(
    id = id,
    kind = HistoryKind.fromRaw(kind),
    refId = refId,
    name = name,
    refStopId = refStopId?.let(::StopId),
    refDirectionId = refDirectionId?.let(::DirectionId),
    site = SiteId.of(backendId, cityId),
    browsedAt = ts,
)

/** 收藏(线路/站点)。 */
class FavoriteRepository(private val dao: FavoriteDao, private val clock: () -> Long = { System.currentTimeMillis() }) {

    /** 限量取收藏(ts 降序);主页等 dashboard 场景避免全量加载。 */
    fun favorites(limit: Int = 20): Flow<List<FavoriteEntry>> = dao.recent(limit).map { list -> list.map { it.toEntry() } }

    fun allFavorites(): Flow<List<FavoriteEntry>> = dao.all().map { list -> list.map { it.toEntry() } }

    suspend fun isFavorite(key: String): Boolean = dao.exists(key)

    /** 收藏状态流(工单 14:详情页不再一次性读取,toggle 后自动更新)。 */
    fun isFavoriteFlow(key: String): Flow<Boolean> = dao.existsFlow(key)

    /**
     * 收藏线路;[refStopId]/[refDirectionId] 记录收藏时页面所在站点/方向,供主页实时到站参照。
     * [site] 是收藏**身份的一部分**(docs/multi-backend.md §10.1):同一后端不同城市的同名线路
     * 是两条收藏,key 必须含站点,否则后收藏的会覆盖前一条。
     */
    suspend fun toggleRoute(
        route: RouteSummary,
        refStopId: StopId? = null,
        refDirectionId: DirectionId? = null,
        site: SiteId? = null,
    ) {
        val key = routeFavoriteKey(route.id, site)
        if (dao.exists(key)) {
            dao.delete(stub(key, FavoriteKind.ROUTE, route.id.raw, route.name))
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
                    backendId = site?.backendId?.raw,
                    cityId = site?.cityId,
                ),
            )
        }
    }

    suspend fun toggleStop(stop: StopSummary, site: SiteId? = null) {
        val key = stopFavoriteKey(stop.id, site)
        if (dao.exists(key)) {
            dao.delete(stub(key, FavoriteKind.STOP, stop.id.raw, stop.name))
        } else {
            dao.upsert(
                FavoriteEntity(
                    key = key,
                    type = FavoriteKind.STOP.raw,
                    refId = stop.id.raw,
                    name = stop.name,
                    ts = clock(),
                    backendId = site?.backendId?.raw,
                    cityId = site?.cityId,
                ),
            )
        }
    }

    /**
     * 按条目删除收藏(关注详情页/列表的「取消关注」)。
     * 键从条目自身的类型、引用与来源站点算出,与写入时走同一个 [favoriteKey] 公式。
     */
    suspend fun deleteFavorite(entry: FavoriteEntry) {
        val key = favoriteKey(entry.type, entry.refId, entry.site)
        dao.delete(stub(key, entry.type, entry.refId, entry.name))
    }

    /** 批量删除(关注详情页批量编辑);键的算法同上,空集合不触碰数据库。 */
    suspend fun deleteFavorites(entries: Collection<FavoriteEntry>) {
        if (entries.isEmpty()) return
        dao.deleteByKeys(entries.map { favoriteKey(it.type, it.refId, it.site) })
    }

    /** 删除的最小实体:`@Delete` 只按主键匹配,其余列无意义。 */
    private fun stub(key: String, type: FavoriteKind, refId: String, name: String) =
        FavoriteEntity(key = key, type = type.raw, refId = refId, name = name, ts = 0)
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
    /** 来源站点;null = 旧行,读取时解析到主站点(docs §10.1)。 */
    val site: SiteId? = null,
)

private fun FavoriteEntity.toEntry() = FavoriteEntry(
    type = FavoriteKind.fromRaw(type),
    refId = refId,
    name = name,
    refStopId = refStopId?.let(::StopId),
    refDirectionId = refDirectionId?.let(::DirectionId),
    site = SiteId.of(backendId, cityId),
)

/**
 * 收藏主键(docs/multi-backend.md §10.1):`<type>:<siteToken>:<refId>`,
 * siteToken = `<backendId>/<cityId?>`;无站点时为空段(旧行/未指定)。
 *
 * **只有这一个生成函数**:主键相等性是收藏判定的唯一依据,多写一处就会让
 * "同一个收藏"在不同路径下算出不同 key,表现为收藏状态漂移。
 */
fun favoriteKey(type: FavoriteKind, refId: String, site: SiteId? = null): String =
    "${type.raw}:${siteToken(site)}:$refId"

fun routeFavoriteKey(id: RouteId, site: SiteId? = null) = favoriteKey(FavoriteKind.ROUTE, id.raw, site)

fun stopFavoriteKey(id: StopId, site: SiteId? = null) = favoriteKey(FavoriteKind.STOP, id.raw, site)

private fun siteToken(site: SiteId?): String =
    site?.let { "${it.backendId.raw}/${it.cityId.orEmpty()}" }.orEmpty()
