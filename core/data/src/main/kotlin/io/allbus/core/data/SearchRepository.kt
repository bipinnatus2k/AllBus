package io.allbus.core.data

import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome

/**
 * 线路/站点搜索:client 目录与站点搜索能力之上的本地过滤/聚合层。
 */
class SearchRepository(private val client: TransitClient) {

    /** 按名称/长名过滤(大小写不敏感);空 query 返回全量目录。 */
    suspend fun searchRoutes(query: String): TransitOutcome<List<RouteSummary>> =
        client.routeCatalog(query.ifBlank { null })

    /** 站点搜索;空 query 返回空结果。 */
    suspend fun searchStops(query: String): TransitOutcome<List<StopSummary>> =
        if (query.isBlank()) TransitOutcome.Ok(emptyList()) else client.stopSearch(query)

    /** 全量目录(供主页"全部线路"或缓存型浏览)。 */
    suspend fun catalog(): TransitOutcome<List<RouteSummary>> = client.routeCatalog(null)
}
