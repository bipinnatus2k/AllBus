package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Notice
import io.allbus.core.model.Page
import io.allbus.core.model.Realtime
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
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

    private class CachedCatalog(val routes: List<RouteSummary>, val atMs: Long)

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

    // ── 一次性能力 ────────────────────────────────────────────────────────────

    /** 线路目录(显式站点):query 传 null 取全量,传值在 TTL 缓存的全量目录上过滤。 */
    suspend fun routeCatalog(
        site: SiteHandle,
        query: String? = null,
    ): TransitOutcome<List<RouteSummary>> = onWork { catalogFor(site, query) }

    private suspend fun catalogFor(
        site: SiteHandle,
        query: String?,
    ): TransitOutcome<List<RouteSummary>> {
        val all = cachedCatalog(site)
        if (query == null) return all
        return all.flatMap { list ->
            TransitOutcome.Ok(
                list.filter {
                    it.name.contains(query, ignoreCase = true) ||
                        it.longName?.contains(query, ignoreCase = true) == true
                },
            )
        }
    }

    /**
     * 线路详情(显式引用):按 [RouteRef.site] 直达对应后端与城市,**不经覆盖路由**
     * (不变量 A:覆盖只影响发现,不影响显式引用能否解析)。
     */
    suspend fun route(ref: RouteRef): TransitOutcome<RouteDetail> = onWork { detailFor(ref) }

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

    suspend fun stopSearch(query: String): TransitOutcome<List<StopSummary>> =
        onWork { withActive(Capability.STOP_SEARCH) { it.stopSearch(query) } }

    /** 就近站点(主站点):按 [center] 取距离升序候选;后端未声明 STOP_NEARBY → Unsupported。 */
    suspend fun stopNearby(center: GeoPoint, limit: Int? = null): TransitOutcome<List<StopSummary>> =
        onWork { withActive(Capability.STOP_NEARBY) { it.stopNearby(center, limit) } }

    suspend fun notices(cursor: Int = 0, pageSize: Int = 20): TransitOutcome<Page<Notice>> =
        onWork { withActive(Capability.NOTICES) { it.notices(cursor, pageSize) } }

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

    /** 手动刷新(下拉/重试):拉模式走轮询引擎,推模式重订阅。 */
    fun refresh(key: PollKey) {
        poller.refresh(key)
        orchestrator.refresh(key)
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
                    catalogCache[site.site] = CachedCatalog(outcome.value, now)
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

    private fun defaultPolicy(manifest: BackendManifest, cap: Capability): RefreshPolicy {
        // 非法/缺省的 hint 回退默认;上限一天,防止溢出或病态轮询
        val hintMs = manifest.pollHintSeconds[cap]
            ?.takeIf { it > 0 }
            ?.let { it.coerceAtMost(86_400) * 1000L }
            ?: return RefreshPolicy()
        return RefreshPolicy(intervalMs = hintMs)
    }
}
