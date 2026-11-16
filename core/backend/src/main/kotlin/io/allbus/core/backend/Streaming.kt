package io.allbus.core.backend

import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopArrivalsQuery
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.flow.Flow

/**
 * 推送升级能力(第一天就在缝上;docs/architecture.md §4)。
 * RealtimeOrchestrator 优先订阅流(冷流:取消即断连),后端未提供时回退宿主轮询。
 * 当前 JS 插件(v1,仅 host.http)不会实现这两个接口;minHostApi 2 的 host.io 推送通道启用后,
 * 由引擎桥接实现。未来原生 WebSocket 后端可直接实现。
 */
interface StopArrivalsStreaming {
    fun observeStopArrivals(query: StopArrivalsQuery): Flow<TransitOutcome<StopArrivals>>
}

interface RouteRealtimeStreaming {
    fun observeRouteRealtime(routeId: RouteId, directionId: DirectionId): Flow<TransitOutcome<RouteRealtime>>
}
