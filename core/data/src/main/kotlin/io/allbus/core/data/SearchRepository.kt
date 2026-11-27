package io.allbus.core.data

import io.allbus.core.backend.BackendState
import io.allbus.core.model.GeoPoint

/**
 * 线路/站点搜索:跨全部可查询站点扇出(docs/multi-backend.md §9.1)。
 *
 * 与 P1 之前的区别:不再是"问唯一激活后端",而是并发问每一个 site,
 * 结果带来源([RouteHit]/[StopHit])——UI 据此显示来源标签并跳到正确的详情页。
 */
class SearchRepository(private val client: TransitClient) {

    /**
     * 搜索线路。`query` 为空 = 全量目录(各站点各自的全量,合并)。
     * [origin] 非空时命中覆盖的站点排前面。
     */
    suspend fun searchRoutes(query: String, origin: GeoPoint? = null): Fanout<RouteHit> =
        client.searchRoutes(query, origin)

    /** 搜索站点;空 query 返回空结果(避免对每个后端发无意义请求)。 */
    suspend fun searchStops(query: String, origin: GeoPoint? = null): Fanout<StopHit> =
        if (query.isBlank()) Fanout(emptyList()) else client.searchStops(query, origin)

    /** 全量目录(供主页"全部线路"或缓存型浏览):即空 query 的线路搜索。 */
    suspend fun catalog(origin: GeoPoint? = null): Fanout<RouteHit> = client.searchRoutes("", origin)

    /** 主站点(历史条目等尚未携带 site 的引用用它兜底,docs/multi-backend.md §7.1)。 */
    suspend fun primarySite(): SiteId? = client.primarySite()?.site

    /**
     * 每个来源站点的展示标签(docs/multi-backend.md §9.1)。
     *
     * 仅在**多来源**时才需要——单来源时标签是纯噪声,故调用方应先判断条目数。
     * 标签取后端自称的城市名/后端名(与设置页覆盖文案同源);聚合型站点带城市名,
     * 否则同一后端的上海与北京结果无法区分。
     */
    suspend fun sourceLabels(sites: Collection<SiteId>): Map<SiteId, String> {
        if (sites.size <= 1) return emptyMap()
        val byBackend = client.backendStates().filterIsInstance<BackendState.Active>()
        return sites.mapNotNull { site ->
            val active = byBackend.firstOrNull { it.manifest.id == site.backendId } ?: return@mapNotNull null
            site to (active.coverage?.cityLabel ?: active.manifest.name)
        }.toMap()
    }
}

/** 本次扇出的来源站点集合——UI 在**多于一个**时才显示来源标签(否则是纯噪声)。 */
fun Fanout<RouteHit>.routeSites(): Set<SiteId> = items.mapTo(mutableSetOf()) { it.site }

fun Fanout<StopHit>.stopSites(): Set<SiteId> = items.mapTo(mutableSetOf()) { it.site }
