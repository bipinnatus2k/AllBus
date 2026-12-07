package io.allbus.core.alerting

import io.allbus.core.data.SiteId
import io.allbus.core.database.ArrivalCacheDao
import io.allbus.core.database.ArrivalCacheEntity

/**
 * 到站缓存的键(docs/multi-backend.md §10.3):`<siteToken>:<stopId>:<routeId?>`。
 * siteToken = `<backendId>/<cityId?>`;无站点时为空段(旧钉选)。
 *
 * 归属 :core:alerting(工单 13):键生成、写入、读取只有一个地方。
 * 写(ArrivalCacheWorker)与读(RouteDetailsGlanceWidget)必须共用 [keyOf]:
 * 此前写方带站点段而读方手拼,两键永不相等,小组件刷新后恒显示「暂无到站」(提交 147cdd1)。
 */
data class ArrivalCacheKey(
    val site: SiteId?,
    val stopId: String,
    val routeId: String?,
) {
    override fun toString(): String {
        val token = site?.let { "${it.backendId.raw}/${it.cityId.orEmpty()}" }.orEmpty()
        return "$token:$stopId:${routeId ?: ""}"
    }
}

/** 缓存命中:不透明负载(调用方自行序列化/反序列化)+ 更新时刻。 */
data class ArrivalCacheEntry(val json: String, val fetchedAtMs: Long)

/**
 * 到站缓存仓库:写入与读取的唯一入口,键在 [ArrivalCacheKey] 内部生成。
 *
 * 过期裁定(工单 13):**无过期**——数据永远显示最后一次取到的结果,
 * 界面只标注「多久前更新」;缓存取不到时小组件显示「暂无到站」。
 */
class ArrivalCacheRepository(private val dao: ArrivalCacheDao) {

    suspend fun store(key: ArrivalCacheKey, json: String, fetchedAtMs: Long) {
        dao.upsert(ArrivalCacheEntity(stopKey = key.toString(), json = json, fetchedAt = fetchedAtMs))
    }

    suspend fun read(key: ArrivalCacheKey): ArrivalCacheEntry? =
        dao.byKey(key.toString())?.let { ArrivalCacheEntry(it.json, it.fetchedAt) }

    suspend fun clear(key: ArrivalCacheKey) {
        dao.deleteByKey(key.toString())
    }
}
