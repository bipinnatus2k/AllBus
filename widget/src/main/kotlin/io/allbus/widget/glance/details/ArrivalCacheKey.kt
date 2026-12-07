package io.allbus.widget.glance.details

import io.allbus.core.data.SiteId

/**
 * 到站缓存的键(docs/multi-backend.md §10.3):`<siteToken>:<stopId>:<routeId?>`。
 * siteToken = `<backendId>/<cityId?>`;无站点时为空段(旧钉选)。
 *
 * 写(ArrivalCacheWorker)与读(RouteDetailsGlanceWidget)必须共用本函数:此前写方带站点段而读方
 * 手拼 `<stopId>:<routeId?>`,两键永不相等,小组件刷新后恒显示「暂无到站」。
 */
internal fun arrivalCacheKey(site: SiteId?, stopId: String, routeId: String?): String {
    val token = site?.let { "${it.backendId.raw}/${it.cityId.orEmpty()}" }.orEmpty()
    return "$token:$stopId:${routeId ?: ""}"
}
