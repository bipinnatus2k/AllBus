package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 消费者门面(UI/提醒/小组件只见到这里,docs/architecture.md §7)。
 * 目录带 TTL 内存缓存;线路详情复用 [RouteDetailCache](与 Resolver 共享,推导免费命中)。
 */
class TransitClient(
    private val registry: BackendRegistry,
    private val orchestrator: RealtimeOrchestrator,
    private val detailCache: RouteDetailCache,
    private val poller: PollEngine,
    private val selector: BackendSelector = BackendSelector { null },
    private val clock: Clock,
    private val catalogTtlMs: Long = 600_000,
) {

    private val catalogMutex = Mutex()
    private var cachedCatalog: List<RouteSummary>? = null
    private var catalogAt = 0L

    // ── 后端协商视图 ───────────────────────────────────────────────────────────

    suspend fun backendStates(): List<BackendState> = registry.states()

    suspend fun supports(cap: Capability): Boolean {
        val (active, _) = registry.active(selector) ?: return false
        return cap in active.granted
    }

    suspend fun activeBackendId(): BackendId? = registry.active(selector)?.first?.manifest?.id

    // ── 一次性能力 ────────────────────────────────────────────────────────────

    /** 线路目录;query 传 null 取全量,传值在 TTL 缓存的全量目录上过滤。 */
    suspend fun routeCatalog(query: String? = null): TransitOutcome<List<RouteSummary>> {
        val all = cachedCatalog()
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

    suspend fun route(routeId: RouteId): TransitOutcome<RouteDetail> =
        withActive(Capability.ROUTE_DETAIL) { detailCache.getOrFetch(it, routeId) }

    suspend fun stopSearch(query: String): TransitOutcome<List<StopSummary>> =
        withActive(Capability.STOP_SEARCH) { it.stopSearch(query) }

    suspend fun notices(cursor: Int = 0, pageSize: Int = 20): TransitOutcome<Page<Notice>> =
        withActive(Capability.NOTICES) { it.notices(cursor, pageSize) }

    // ── 实时能力(推拉统一) ─────────────────────────────────────────────────────

    fun observeStopArrivals(
        stopId: StopId,
        routeId: RouteId? = null,
        policy: RefreshPolicy? = null,
    ): Flow<Realtime<StopArrivals>> = flow {
        val entry = registry.active(selector)
        if (entry == null) {
            emit(Realtime.Error<StopArrivals>(TransitError.Unsupported(Capability.STOP_ARRIVALS, "无激活后端")))
            return@flow
        }
        val (active, backend) = entry
        val effective = policy ?: defaultPolicy(active.manifest, Capability.STOP_ARRIVALS)
        emitAll(orchestrator.stopArrivals(backend, StopArrivalsQuery(stopId, routeId), effective))
    }

    fun observeRouteRealtime(
        routeId: RouteId,
        directionId: DirectionId,
        policy: RefreshPolicy? = null,
    ): Flow<Realtime<RouteRealtime>> = flow {
        val entry = registry.active(selector)
        if (entry == null) {
            emit(Realtime.Error<RouteRealtime>(TransitError.Unsupported(Capability.ROUTE_REALTIME, "无激活后端")))
            return@flow
        }
        val (active, backend) = entry
        val effective = policy ?: defaultPolicy(active.manifest, Capability.ROUTE_REALTIME)
        emitAll(orchestrator.routeRealtime(backend, routeId, directionId, effective))
    }

    /** 手动刷新(下拉/重试):转发给轮询引擎的 conflated 信号。 */
    fun refresh(key: PollKey) = poller.refresh(key)

    // ── internals ────────────────────────────────────────────────────────────

    private suspend fun cachedCatalog(): TransitOutcome<List<RouteSummary>> = catalogMutex.withLock {
        val now = clock.millis()
        cachedCatalog?.takeIf { now - catalogAt < catalogTtlMs }?.let { return TransitOutcome.Ok(it) }
        val (active, backend) = registry.active(selector)
            ?: return TransitOutcome.Err(TransitError.Unsupported(Capability.ROUTE_CATALOG, "无激活后端"))
        when (val outcome = backend.routeCatalog(null)) {
            is TransitOutcome.Ok -> {
                cachedCatalog = outcome.value
                catalogAt = now
                outcome
            }
            is TransitOutcome.Err -> outcome
        }
    }

    private suspend fun <T> withActive(
        cap: Capability,
        block: suspend (TransitBackend) -> TransitOutcome<T>,
    ): TransitOutcome<T> {
        val (_, backend) = registry.active(selector)
            ?: return TransitOutcome.Err(TransitError.Unsupported(cap, "无激活后端"))
        return block(backend)
    }

    private fun defaultPolicy(manifest: BackendManifest, cap: Capability): RefreshPolicy {
        val hintMs = manifest.pollHintSeconds[cap]?.let { it * 1000L } ?: return RefreshPolicy()
        return RefreshPolicy(intervalMs = hintMs)
    }
}
