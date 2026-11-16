package io.allbus.core.data

import io.allbus.core.model.RouteSummary
import io.allbus.core.model.TransitOutcome

/**
 * 线路搜索:client 目录 TTL 缓存之上的本地过滤层(含历史写入钩子,由 P7 的
 * HistoryRepository 通过构造参数注入回调,保持 data 不依赖 database)。
 */
class SearchRepository(private val client: TransitClient) {

    /** 按名称/长名过滤(大小写不敏感);空 query 返回全量目录。 */
    suspend fun searchRoutes(query: String): TransitOutcome<List<RouteSummary>> =
        client.routeCatalog(query.ifBlank { null })

    /** 全量目录(供主页"全部线路"或缓存型浏览)。 */
    suspend fun catalog(): TransitOutcome<List<RouteSummary>> = client.routeCatalog(null)
}
