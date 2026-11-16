package io.allbus.core.data

import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteRealtimeStreaming
import io.allbus.core.backend.StopArrivalsStreaming
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopArrivalsQuery
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 推拉统一(docs/architecture.md §4):后端实现流式能力接口 → 订阅冷流(取消即断连);
 * 否则回退宿主 [PollEngine] 轮询。v1 JS 插件为拉模式;推送传输等 minHostApi 2 的 host.io。
 */
class RealtimeOrchestrator(
    private val resolver: CapabilityResolver,
    private val poller: PollEngine,
    private val clock: Clock,
) {
    fun stopArrivals(
        backend: TransitBackend,
        query: StopArrivalsQuery,
        policy: RefreshPolicy,
    ): Flow<Realtime<StopArrivals>> {
        if (backend is StopArrivalsStreaming) {
            return backend.observeStopArrivals(query).map { it.toRealtime() }
        }
        return poller.observe(policy, PollKey.Arrivals(query.stopId, query.routeId)) {
            resolver.stopArrivals(backend, query)
        }
    }

    fun routeRealtime(
        backend: TransitBackend,
        routeId: RouteId,
        directionId: DirectionId,
        policy: RefreshPolicy,
    ): Flow<Realtime<RouteRealtime>> {
        if (backend is RouteRealtimeStreaming) {
            return backend.observeRouteRealtime(routeId, directionId).map { it.toRealtime() }
        }
        return poller.observe(policy, PollKey.Realtime(routeId, directionId)) {
            resolver.routeRealtime(backend, routeId, directionId)
        }
    }

    /** 流式快照 → Realtime:Error(last) 由流自行维护(推送型后端有连接状态,v1 简化为无缓存)。 */
    private fun <T> TransitOutcome<T>.toRealtime(): Realtime<T> = when (this) {
        is TransitOutcome.Ok -> Realtime.Ready(value, clock.millis())
        is TransitOutcome.Err ->
            if (error is TransitError.Empty) Realtime.Empty else Realtime.Error(error, last = null)
    }
}
