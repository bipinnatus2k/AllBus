package io.allbus.core.data

import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendState
import io.allbus.core.model.Capability
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.distanceMetersTo
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/*
 * 多站点扇出查询(docs/multi-backend.md §9.1)。扩展函数而非成员:
 * 扇出是**组合已有单站点接口**的策略,不是 TransitClient 的新能力;
 * 放进类里会让每加一种扇出(搜索/附近/未来公告)都撑大类接口。
 *
 * 三条语义(与 Fanout 一致):
 * - 未声明能力的站点**跳过**(不是失败,不提示用户);
 * - 单路失败不影响其它路,只要有一路成功整体即成功;
 * - **不按名字去重**——不同后端的"1路"本就是两条线路。
 */

/** 线路搜索扇出:结果带来源站点。 */
suspend fun TransitClient.searchRoutes(
    query: String,
    origin: GeoPoint? = null,
): Fanout<RouteHit> {
    val sites = rankByCoverage(activeSites(), origin)
    val merged = fanOutBySite(sites, Capability.ROUTE_CATALOG) { site ->
        routeCatalog(site, query)
    }
    return merged.mapItems { site, summary -> RouteHit(site, summary) }
}

/** 站点搜索扇出:结果带来源站点。 */
suspend fun TransitClient.searchStops(
    query: String,
    origin: GeoPoint? = null,
): Fanout<StopHit> {
    val sites = rankByCoverage(activeSites(), origin)
    val merged = fanOutBySite(sites, Capability.STOP_SEARCH) { site ->
        site.backend.stopSearch(query)
    }
    return merged.mapItems { site, summary -> StopHit(site, summary) }
}

/**
 * 就近站点扇出(工单 06/07:范围筛选 + 距离上限):
 * - 范围:覆盖范围包含 [center] 的站点 + 最近城市所属的站点参与查询;
 *   无覆盖信息的站点**默认不查**(改动 docs/multi-backend.md §8「无覆盖仍参与扇出」),
 *   [includeUnknown] 为 true 时手动加入(设置页开关)。
 * - 距离:超过 [maxDistanceMeters] 的候选在数据层过滤(不依赖各插件自律);
 *   无坐标的站一并丢弃(无法判定「在附近」,保留会误导用户)。
 * - 范围判定与结果缓存:结果按「center + 参与站点」在调用方(HomeViewModel flatMapLatest)
 *   以 60 秒 TTL 复用;范围计算读 coverage 快照(与排序同源),无重复计算。
 */
suspend fun TransitClient.stopNearbyFanout(
    center: GeoPoint,
    limit: Int? = null,
    maxDistanceMeters: Double = DEFAULT_NEARBY_MAX_DISTANCE_METERS,
    includeUnknown: Boolean = false,
): Fanout<StopHit> {
    val states = backendStates().filterIsInstance<BackendState.Active>()
        .associate { it.manifest.id to it.coverage }
    val sites = activeSites()
    val participating = sites.filter { site ->
        val bounds = states[site.site.backendId]?.bounds
        when {
            bounds != null && bounds.contains(center) -> true // 覆盖包含定位点
            bounds != null -> site.site.cityId != null && nearestCityHit(site, center, sites, states)
            else -> includeUnknown // 无覆盖信息:默认不查(docs §8 修改处)
        }
    }
    val merged = fanOutBySite(participating, Capability.STOP_NEARBY) { site ->
        site.backend.stopNearby(center, null) // 各路先取全量,全局归并后再截断
    }
    val hits = merged.mapItems { site, summary -> StopHit(site, summary) }
    val ranked = hits.items
        .mapNotNull { hit ->
            val distance = hit.summary.position?.let { center.distanceMetersTo(it) }
                ?: return@mapNotNull null // 无坐标 = 无法判定「在附近」,丢弃
            if (distance > maxDistanceMeters) return@mapNotNull null
            hit
        }
        .sortedBy { hit -> center.distanceMetersTo(hit.summary.position!!) }
    return Fanout(
        items = if (limit == null) ranked else ranked.take(limit),
        failures = hits.failures,
        skipped = hits.skipped,
    )
}

/**
 * 「最近的城市」判定:与 AutoCityResolver 同一规则(城市中心 120km 内取最近)。
 * 聚合型站点没有逐城坐标——覆盖 bounds 是唯一覆盖面,bounds 中心(min/max 均值)
 * 作为「该城离得多远」的近似(城市粒度足够「该后端是否值得问」的判定)。
 */
private fun nearestCityHit(
    site: SiteHandle,
    center: GeoPoint,
    sites: List<SiteHandle>,
    states: Map<BackendId, BackendCoverage?>,
): Boolean {
    if (site.site.cityId == null) return false
    val myBounds = states[site.site.backendId]?.bounds ?: return false
    val myDistance = center.distanceMetersTo(centerApprox(myBounds))
    // 比较对象是**其它后端**的 bounds 中心;更近者胜,胜出才参与查询。
    val others = sites.filter { it.site.backendId != site.site.backendId && it.site.cityId != null }
    return others.none { other ->
        states[other.site.backendId]?.bounds
            ?.let { center.distanceMetersTo(centerApprox(it)) < myDistance } ?: false
    }
}

/** 包围盒中心(min/max 均值;近似「城市中心」,判定粒度到「是否参与附近查询」足够)。 */
private fun centerApprox(bounds: io.allbus.core.model.GeoBounds): GeoPoint =
    GeoPoint((bounds.minLat + bounds.maxLat) / 2.0, (bounds.minLon + bounds.maxLon) / 2.0)

/** 默认距离上限(工单 07):2 公里。 */
const val DEFAULT_NEARBY_MAX_DISTANCE_METERS = 2_000.0

// ── 内部实现 ─────────────────────────────────────────────────────────────────

/**
 * 扇出的核心:**每路结果与来源站点一起保留**。
 *
 * 这是 [Fanout] 无法直接复用的原因:`Fanout<T>` 只有扁平 items,而扇出查询必须
 * 记住每条来自哪个站点(否则跳详情会跳错后端/城市)。故这里用 [SiteFanout] 承载配对。
 */
private class SiteFanout<T>(
    val items: List<Pair<SiteId, T>>,
    val failures: List<SiteFailure>,
    val skipped: List<SiteId>,
) {
    fun <R> mapItems(transform: (SiteId, T) -> R): Fanout<R> = Fanout(
        items = items.map { (site, value) -> transform(site, value) },
        failures = failures,
        skipped = skipped,
    )
}

private suspend fun <T> fanOutBySite(
    sites: List<SiteHandle>,
    capability: Capability,
    query: suspend (SiteHandle) -> TransitOutcome<List<T>>,
): SiteFanout<T> = coroutineScope {
    val skipped = mutableListOf<SiteId>()
    val participating = sites.filter { site ->
        (capability in site.backend.manifest.capabilities).also { supported ->
            if (!supported) skipped += site.site
        }
    }
    // 并发:总延迟 = 最慢一路,而不是各路之和
    val results = participating
        .map { site -> site to async { query(site) } }
        .map { (site, deferred) -> site to deferred.await() }

    val items = mutableListOf<Pair<SiteId, T>>()
    val failures = mutableListOf<SiteFailure>()
    results.forEach { (site, outcome) ->
        when (outcome) {
            is TransitOutcome.Ok -> outcome.value.forEach { items += site.site to it }
            is TransitOutcome.Err ->
                // 声称支持却在运行时 Unsupported → 视为不参与,不打扰用户
                if (outcome.error !is TransitError.Unsupported) {
                    failures += SiteFailure(site.site, outcome.error)
                }
        }
    }
    SiteFanout(items = items, failures = failures, skipped = skipped)
}

/**
 * 按覆盖命中排序:命中该点的站点排前面(用户就在那座城,那里的"1路"更可能是他要的)。
 * 无覆盖信息不参与排序,保持后端原序(稳定排序,不会打乱作者意图的顺序)。
 */
private suspend fun TransitClient.rankByCoverage(sites: List<SiteHandle>, origin: GeoPoint?): List<SiteHandle> {
    if (origin == null) return sites
    val covered: Map<SiteId, BackendCoverage> = buildMap {
        backendStates().filterIsInstance<BackendState.Active>().forEach { active ->
            active.coverage?.let { put(SiteId(active.manifest.id), it) }
        }
    }
    return sites.sortedByDescending { site ->
        val bounds = covered[site.site]?.bounds
        if (bounds != null && bounds.contains(origin)) 1 else 0
    }
}
