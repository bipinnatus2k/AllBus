package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.FareQuery
import io.allbus.core.model.FareQuote
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Notice
import io.allbus.core.model.Page
import io.allbus.core.model.Realtime
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopArrivalsQuery
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.flatMap
import java.time.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 消费者门面(UI/提醒/小组件只见到这里,docs/architecture.md §7)。
 * 目录带 TTL 内存缓存;线路详情复用 [RouteDetailCache](与 Resolver 共享,推导免费命中)。
 *
 * [workDispatcher] 非空时全部取数/解码经 [withContext] / `flowOn` 移出调用者线程
 * (生产装配传 `Dispatchers.Default`;测试默认 null 保持内联,虚拟时间可控)。
 */

@Suppress("TooManyFunctions") // 消费者门面按能力分组;主站点版与显式引用版都是一等接口(工单 05 重开 §7.3)
class TransitClient(
    private val registry: BackendRegistry,
    private val orchestrator: RealtimeOrchestrator,
    private val detailCache: RouteDetailCache,
    private val poller: PollEngine,
    private val selector: BackendSelector = BackendSelector { null },
    private val clock: Clock,
    private val catalogTtlMs: Long = 600_000,
    private val workDispatcher: CoroutineDispatcher? = null,
) {

    private val catalogMutex = Mutex()

    /** 目录缓存按**站点**隔离(docs/multi-backend.md §9.3):同后端不同城市目录本就不同。 */
    private val catalogCache = mutableMapOf<SiteId, CachedCatalog>()

    private class CachedCatalog(val routes: List<RouteSummary>, val atMs: Long) {
        /** TTL 内且目录非空(空目录不作为缓存命中,搜索型后端必须每次带 query 重拉)。 */
        fun isFresh(nowMs: Long, ttlMs: Long): Boolean =
            nowMs - atMs < ttlMs && routes.isNotEmpty()
    }

    // ── 后端协商视图 ───────────────────────────────────────────────────────────

    suspend fun backendStates(): List<BackendState> = onWork { registry.states() }

    /** 全部可查询站点(每激活后端一条;聚合型已按当前城市派生,docs/multi-backend.md §7.1)。 */
    suspend fun activeSites(): List<SiteHandle> = onWork { registry.activeSites() }

    /**
     * 「主站点」:用户选中的后端 + 其当前城市。单后端装载下就是那唯一一个。
     * 无可用后端 → null(调用方按 Unsupported 降级)。
     */
    suspend fun primarySite(): SiteHandle? = onWork { resolvePrimarySite() }

    private suspend fun resolvePrimarySite(): SiteHandle? {
        val (active, backend) = registry.active(selector) ?: return null
        return registry.activeSites().firstOrNull { it.site.backendId == active.manifest.id }
            // 聚合型后端但当前城市未确定:回退成单城市视图(不带 cityId),仍可查公告等
            ?: SiteHandle(SiteId(backend.manifest.id), backend)
    }

    /**
     * 当前主站点后端是否声明了该能力(UI 决定是否展示增强区块;不触发取数)。
     * 例如场景化公告横幅只在后端声明 [Capability.NOTICE_SCOPES] 时才有意义。
     */
    suspend fun supports(cap: Capability): Boolean = supports(cap, null)

    /** 指定站点/城市的能力声明(显式引用详情页用);null = 主站点。 */
    suspend fun supports(cap: Capability, site: SiteId?): Boolean = cap in capabilities(site)

    /** 按解算取能力声明:Primary 落到主站点,解不出主站点 = 空集。 */
    suspend fun supports(cap: Capability, resolution: SiteResolution): Boolean =
        cap in capabilities(resolution)

    /**
     * 指定站点/城市的全部已声明能力(增强区块统一按集合门控:§19「manifest 声明后宿主才展示」);
     * null = 主站点;无可用后端 = 空集(所有增强区块隐藏)。
     */
    suspend fun capabilities(site: SiteId? = null): Set<Capability> = onWork {
        val backend = if (site == null) resolvePrimarySite()?.backend else registry.backendFor(site)
        backend?.manifest?.capabilities ?: emptySet()
    }

    /** 按解算取能力集合:Primary 落到主站点,解不出主站点 = 空集。 */
    suspend fun capabilities(resolution: SiteResolution): Set<Capability> =
        capabilities(resolution.resolveSite { primarySite()?.site })

    // ── 一次性能力(显式引用版与主站点版都是一等成员;工单 05 收回 §7.3 的扩展函数裁定) ──

    /** 线路目录(显式站点):query 传 null 取全量,传值在 TTL 缓存的全量目录上过滤。 */
    suspend fun routeCatalog(
        site: SiteHandle,
        query: String? = null,
    ): TransitOutcome<List<RouteSummary>> = onWork { catalogFor(site, query) }

    /** 线路目录(主站点):query 传 null 取全量。 */
    suspend fun routeCatalog(query: String? = null): TransitOutcome<List<RouteSummary>> =
        routeCatalogOrUnsupported(query, Capability.ROUTE_CATALOG) { site, q -> catalogFor(site, q) }

    private suspend fun routeCatalogOrUnsupported(
        query: String?,
        cap: Capability,
        block: suspend (SiteHandle, String?) -> TransitOutcome<List<RouteSummary>>,
    ): TransitOutcome<List<RouteSummary>> {
        val site = primarySite() ?: return TransitOutcome.Err(TransitError.Unsupported(cap, "无激活后端"))
        return block(site, query)
    }

    private suspend fun catalogFor(
        site: SiteHandle,
        query: String?,
    ): TransitOutcome<List<RouteSummary>> {
        if (query == null) return cachedCatalog(site)
        // 目录型后端:全量目录已在缓存里 → 本地过滤,不必每次按键重拉。
        catalogMutex.withLock {
            catalogCache[site.site]?.takeIf { it.isFresh(clock.millis(), catalogTtlMs) }
        }?.let { cached -> return filterCatalog(cached.routes, query) }
        // 搜索型后端(如车来了):上游没有全量目录,route_catalog 必须带关键字才会返回结果。
        // 不能先以 null 取全量再本地过滤,否则会拿到空目录并缓存。
        if (Capability.ROUTE_CATALOG !in site.backend.manifest.capabilities) {
            return TransitOutcome.Err(TransitError.Unsupported(Capability.ROUTE_CATALOG))
        }
        return site.backend.routeCatalog(query).flatMap { list -> filterCatalog(list, query) }
    }

    /** 名称过滤兜底:即使后端忽略 query(静态目录型),宿主仍只返回命中项。 */
    private fun filterCatalog(routes: List<RouteSummary>, query: String): TransitOutcome<List<RouteSummary>> =
        TransitOutcome.Ok(
            routes.filter {
                it.name.contains(query, ignoreCase = true) ||
                    it.longName?.contains(query, ignoreCase = true) == true
            },
        )

    /**
     * 线路详情(显式引用):按 [RouteRef.site] 直达对应后端与城市,**不经覆盖路由**
     * (不变量 A:覆盖只影响发现,不影响显式引用能否解析)。
     */
    suspend fun route(ref: RouteRef): TransitOutcome<RouteDetail> = onWork { detailFor(ref) }

    /** 线路详情(主站点)。 */
    suspend fun route(routeId: RouteId): TransitOutcome<RouteDetail> = route(SiteResolution.Primary, routeId)

    /** 线路详情(按解算):Primary 落主站点,解不出 = Unsupported。 */
    suspend fun route(resolution: SiteResolution, routeId: RouteId): TransitOutcome<RouteDetail> {
        val site = resolution.resolveSite { primarySite()?.site }
            ?: return TransitOutcome.Err(TransitError.Unsupported(Capability.ROUTE_DETAIL, "无激活后端"))
        return route(RouteRef(site, routeId))
    }

    private suspend fun detailFor(ref: RouteRef): TransitOutcome<RouteDetail> {
        val backend = registry.backendFor(ref.site)
            ?: return TransitOutcome.Err(
                TransitError.Unsupported(Capability.ROUTE_DETAIL, "站点不可用: ${ref.site}"),
            )
        if (Capability.ROUTE_DETAIL !in backend.manifest.capabilities) {
            return TransitOutcome.Err(TransitError.Unsupported(Capability.ROUTE_DETAIL))
        }
        return detailCache.getOrFetch(backend, ref.site.cityId, ref.routeId)
    }

    /** 就近站点(主站点):按 [center] 取距离升序候选;后端未声明 STOP_NEARBY → Unsupported。 */
    suspend fun stopNearby(center: GeoPoint, limit: Int? = null): TransitOutcome<List<StopSummary>> =
        onWork { withActive(Capability.STOP_NEARBY) { it.stopNearby(center, limit) } }

    /** 公告(主站点):分页游标语义见 [Page]。 */
    suspend fun notices(cursor: Int = 0, pageSize: Int = 20): TransitOutcome<Page<Notice>> =
        onWork { withActive(Capability.NOTICES) { it.notices(cursor, pageSize) } }

    /** 公告(显式站点):线路/站点详情按自身站点取公告,避免跨后端串数据。 */
    suspend fun notices(site: SiteId, cursor: Int = 0, pageSize: Int = 20): TransitOutcome<Page<Notice>> =
        onWork { withBackendForSite(site, Capability.NOTICES) { it.notices(cursor, pageSize) } }

    /** 公告(按解算):Primary 落主站点,解不出读主站点版的 Unsupported 路径。 */
    suspend fun notices(resolution: SiteResolution, cursor: Int = 0, pageSize: Int = 20): TransitOutcome<Page<Notice>> {
        val site = resolution.resolveSite { primarySite()?.site } ?: return notices(cursor, pageSize)
        return notices(site, cursor, pageSize)
    }

    /** 站点层级/站台/站内路径(显式站点)。未声明 STATION_DETAIL → Unsupported。 */
    suspend fun stationDetail(site: SiteHandle, stopId: StopId): TransitOutcome<StationInfo> =
        onWork { withBackendForSite(site.site, Capability.STATION_DETAIL) { it.stationDetail(stopId) } }

    /** 站点层级(显式站点 id;详情 VM 免去先 activeSites 线性找 handle)。 */
    suspend fun stationDetail(site: SiteId, stopId: StopId): TransitOutcome<StationInfo> =
        onWork { withBackendForSite(site, Capability.STATION_DETAIL) { it.stationDetail(stopId) } }

    /** 站点层级(主站点)。 */
    suspend fun stationDetail(stopId: StopId): TransitOutcome<StationInfo> =
        stationDetail(SiteResolution.Primary, stopId)

    /** 站点层级(按解算):Primary 落主站点,解不出 = Unsupported。 */
    suspend fun stationDetail(resolution: SiteResolution, stopId: StopId): TransitOutcome<StationInfo> {
        val site = resolution.resolveSite { primarySite()?.site }
            ?: return TransitOutcome.Err(TransitError.Unsupported(Capability.STATION_DETAIL, "无激活后端"))
        return stationDetail(site, stopId)
    }

    /** 起终点票价试算(显式站点)。未声明 FARE_QUOTE → Unsupported。 */
    suspend fun fareQuote(site: SiteHandle, query: FareQuery): TransitOutcome<FareQuote> =
        onWork { withBackendForSite(site.site, Capability.FARE_QUOTE) { it.fareQuote(query) } }

    /** 起终点票价试算(显式站点 id;未声明 FARE_QUOTE → Unsupported)。 */
    suspend fun fareQuote(site: SiteId, query: FareQuery): TransitOutcome<FareQuote> =
        onWork { withBackendForSite(site, Capability.FARE_QUOTE) { it.fareQuote(query) } }

    /** 起终点票价试算(主站点)。 */
    suspend fun fareQuote(query: FareQuery): TransitOutcome<FareQuote> = fareQuote(SiteResolution.Primary, query)

    /** 起终点票价试算(按解算):Primary 落主站点,解不出 = Unsupported。 */
    suspend fun fareQuote(resolution: SiteResolution, query: FareQuery): TransitOutcome<FareQuote> {
        val site = resolution.resolveSite { primarySite()?.site }
            ?: return TransitOutcome.Err(TransitError.Unsupported(Capability.FARE_QUOTE, "无激活后端"))
        return fareQuote(site, query)
    }

    // ── 实时能力(推拉统一) ─────────────────────────────────────────────────────

    /**
     * 站点到站(显式引用):按 [StopRef.site] 直达对应后端与城市。某站点不可用时
     * **只让这一行**落到 Error,不牵连同屏其它行(docs/multi-backend.md §9.2)。
     */
    fun observeStopArrivals(
        ref: StopRef,
        routeId: RouteId? = null,
        policy: RefreshPolicy? = null,
    ): Flow<Realtime<StopArrivals>> = flow {
        val handle = registry.activeSites().firstOrNull { it.site == ref.site }
        val backend = handle?.backend ?: registry.backendFor(ref.site)
        if (backend == null) {
            emit(Realtime.Error<StopArrivals>(TransitError.Unsupported(Capability.STOP_ARRIVALS, "站点不可用: ${ref.site}")))
            return@flow
        }
        val effective = policy ?: defaultPolicy(backend.manifest, Capability.STOP_ARRIVALS)
        emitAll(orchestrator.stopArrivals(backend, ref.site, StopArrivalsQuery(ref.stopId, routeId), effective))
    }.workOn()

    /** 站点到站(主站点):补 site 参数后转调显式引用版。 */
    fun observeStopArrivals(
        stopId: StopId,
        routeId: RouteId? = null,
        policy: RefreshPolicy? = null,
    ): Flow<Realtime<StopArrivals>> = observeStopArrivals(SiteResolution.Primary, stopId, routeId, policy)

    /** 站点到站(按解算):Primary 落主站点,解不出 = Error。 */
    fun observeStopArrivals(
        resolution: SiteResolution,
        stopId: StopId,
        routeId: RouteId? = null,
        policy: RefreshPolicy? = null,
    ): Flow<Realtime<StopArrivals>> = flow {
        val site = resolution.resolveSite { primarySite()?.site }
        if (site == null) {
            emit(Realtime.Error<StopArrivals>(TransitError.Unsupported(Capability.STOP_ARRIVALS, "无激活后端")))
            return@flow
        }
        emitAll(observeStopArrivals(StopRef(site, stopId), routeId, policy))
    }

    /** 线路实时(显式引用)。 */
    fun observeRouteRealtime(
        ref: RouteRef,
        directionId: DirectionId,
        policy: RefreshPolicy? = null,
    ): Flow<Realtime<RouteRealtime>> = flow {
        val handle = registry.activeSites().firstOrNull { it.site == ref.site }
        val backend = handle?.backend ?: registry.backendFor(ref.site)
        if (backend == null) {
            emit(Realtime.Error<RouteRealtime>(TransitError.Unsupported(Capability.ROUTE_REALTIME, "站点不可用: ${ref.site}")))
            return@flow
        }
        val effective = policy ?: defaultPolicy(backend.manifest, Capability.ROUTE_REALTIME)
        emitAll(orchestrator.routeRealtime(backend, ref.site, ref.routeId, directionId, effective))
    }.workOn()

    /** 线路实时(主站点):补 site 参数后转调显式引用版。 */
    fun observeRouteRealtime(
        routeId: RouteId,
        directionId: DirectionId,
        policy: RefreshPolicy? = null,
    ): Flow<Realtime<RouteRealtime>> = observeRouteRealtime(SiteResolution.Primary, routeId, directionId, policy)

    /** 线路实时(按解算):Primary 落主站点,解不出 = Error。 */
    fun observeRouteRealtime(
        resolution: SiteResolution,
        routeId: RouteId,
        directionId: DirectionId,
        policy: RefreshPolicy? = null,
    ): Flow<Realtime<RouteRealtime>> = flow {
        val site = resolution.resolveSite { primarySite()?.site }
        if (site == null) {
            emit(Realtime.Error<RouteRealtime>(TransitError.Unsupported(Capability.ROUTE_REALTIME, "无激活后端")))
            return@flow
        }
        emitAll(observeRouteRealtime(RouteRef(site, routeId), directionId, policy))
    }

    /** 手动刷新(下拉/重试):拉模式走轮询引擎,推模式重订阅。 */
    fun refresh(key: PollKey) {
        poller.refresh(key)
        orchestrator.refresh(key)
    }

    /**
     * 手动刷新(工单 03):调用方只说「刷新这一条」,站点解算与键拼装都在数据层——
     * 与订阅同源(订阅时的键在 RealtimeOrchestrator 由同一组参数固定),不再出现调用方
     * 二次解析站点导致键对不上、刷新被悄悄丢弃的问题。
     *
     * @return false = Primary 解不出主站点(无激活后端)。true = 信号已发;**不保证有订阅者**
     * (无订阅键被静默丢弃——与旧行为一致;确知是否命中需把信号表暴露到接口,不值)。
     */
    suspend fun refreshRouteRealtime(resolution: SiteResolution, routeId: RouteId, directionId: DirectionId): Boolean {
        val site = resolution.resolveSite { primarySite()?.site } ?: return false
        val key = PollKey.Realtime(site, routeId, directionId)
        poller.refresh(key)
        orchestrator.refresh(key)
        return true
    }

    /** 站点刷新(工单 03):语义同 [refreshRouteRealtime];false = 无激活后端。 */
    suspend fun refreshStopArrivals(resolution: SiteResolution, stopId: StopId, routeId: RouteId?): Boolean {
        val site = resolution.resolveSite { primarySite()?.site } ?: return false
        val key = PollKey.Arrivals(site, stopId, routeId)
        poller.refresh(key)
        orchestrator.refresh(key)
        return true
    }

    /** 插件启停/配置变更后:释放旧插件并清空目录/详情缓存,避免旧后端数据残留。 */
    suspend fun reloadBackends() = onWork {
        registry.invalidate()
        catalogMutex.withLock { catalogCache.clear() }
        detailCache.clear()
    }

    // ── internals ────────────────────────────────────────────────────────────

    /** 非空时把取数/解码移出调用者线程;测试默认 null = 内联执行(虚拟时间可控)。 */
    private suspend fun <T> onWork(block: suspend () -> T): T {
        val dispatcher = workDispatcher ?: return block()
        return withContext(dispatcher) { block() }
    }

    private fun <T> Flow<T>.workOn(): Flow<T> {
        val dispatcher = workDispatcher ?: return this
        return flowOn(dispatcher)
    }

    /** 目录按站点缓存(docs/multi-backend.md §9.3):同后端不同城市的目录不同,必须分开。 */
    private suspend fun cachedCatalog(site: SiteHandle): TransitOutcome<List<RouteSummary>> =
        catalogMutex.withLock {
            val now = clock.millis()
            val cached = catalogCache[site.site]
            if (cached != null && now - cached.atMs < catalogTtlMs) {
                return TransitOutcome.Ok(cached.routes)
            }
            if (Capability.ROUTE_CATALOG !in site.backend.manifest.capabilities) {
                return TransitOutcome.Err(TransitError.Unsupported(Capability.ROUTE_CATALOG))
            }
            when (val outcome = site.backend.routeCatalog(null)) {
                is TransitOutcome.Ok -> {
                    // 空目录不缓存:搜索型后端(目录必须带 query)返回空表会击穿 TTL 每次重拉;
                    // 目录型后端真为空也只浪费一次上游调用
                    if (outcome.value.isNotEmpty()) catalogCache[site.site] = CachedCatalog(outcome.value, now)
                    outcome
                }
                is TransitOutcome.Err -> outcome
            }
        }

    private suspend fun <T> withActive(
        cap: Capability,
        block: suspend (TransitBackend) -> TransitOutcome<T>,
    ): TransitOutcome<T> {
        val site = resolvePrimarySite()
            ?: return TransitOutcome.Err(TransitError.Unsupported(cap, "无激活后端"))
        if (cap !in site.backend.manifest.capabilities) return TransitOutcome.Err(TransitError.Unsupported(cap))
        return block(site.backend)
    }

    /** 显式站点版能力委派(站点解析 + 能力门控单点;主站点版见 [withActive])。 */
    private suspend fun <T> withBackendForSite(
        site: SiteId,
        cap: Capability,
        block: suspend (TransitBackend) -> TransitOutcome<T>,
    ): TransitOutcome<T> {
        val backend = registry.backendFor(site)
            ?: return TransitOutcome.Err(TransitError.Unsupported(cap, "站点不可用: $site"))
        if (cap !in backend.manifest.capabilities) return TransitOutcome.Err(TransitError.Unsupported(cap))
        return block(backend)
    }

    private fun defaultPolicy(manifest: BackendManifest, cap: Capability): RefreshPolicy {
        // 非法/缺省的 hint 回退默认;上限一天,防止溢出或病态轮询
        val hintMs = manifest.pollHintSeconds[cap]
            ?.takeIf { it > 0 }
            ?.let { it.coerceAtMost(86_400) * 1000L }
            ?: return RefreshPolicy()
        return RefreshPolicy(intervalMs = hintMs)
    }
}
