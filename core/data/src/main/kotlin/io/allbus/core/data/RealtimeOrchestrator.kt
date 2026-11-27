package io.allbus.core.data

import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteRealtimeStreaming
import io.allbus.core.backend.StopArrivalsStreaming
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopArrivalsQuery
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * 推拉统一(docs/architecture.md §4):后端实现流式能力接口 → 订阅冷流(取消即断连);
 * 否则回退宿主 [PollEngine] 轮询。v1 JS 插件为拉模式;推送传输等 minHostApi 2 的 host.io。
 */
class RealtimeOrchestrator(
    private val resolver: CapabilityResolver,
    private val poller: PollEngine,
    private val clock: Clock,
) {

    // 推模式没有轮询信号:手动刷新 = 取消当前订阅并重新订阅一次
    private val streamRefresh = MutableSharedFlow<PollKey>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** 推模式刷新信号;拉模式由 PollEngine 自己处理,这里无副作用。 */
    fun refresh(key: PollKey) {
        streamRefresh.tryEmit(key)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun stopArrivals(
        backend: TransitBackend,
        site: SiteId,
        query: StopArrivalsQuery,
        policy: RefreshPolicy,
    ): Flow<Realtime<StopArrivals>> {
        val key = PollKey.Arrivals(site, query.stopId, query.routeId)
        if (backend is StopArrivalsStreaming) {
            return streamRefresh
                .filter { it == key }
                .onStart { emit(key) }
                .flatMapLatest { backend.observeStopArrivals(query).map { outcome -> outcome.toRealtime() } }
        }
        return poller.observe(policy, key) {
            resolver.stopArrivals(backend, query)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun routeRealtime(
        backend: TransitBackend,
        site: SiteId,
        routeId: RouteId,
        directionId: DirectionId,
        policy: RefreshPolicy,
    ): Flow<Realtime<RouteRealtime>> {
        val key = PollKey.Realtime(site, routeId, directionId)
        if (backend is RouteRealtimeStreaming) {
            return streamRefresh
                .filter { it == key }
                .onStart { emit(key) }
                .flatMapLatest { backend.observeRouteRealtime(routeId, directionId).map { outcome -> outcome.toRealtime() } }
        }
        return poller.observe(policy, key) {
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
