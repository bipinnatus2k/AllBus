package io.allbus.core.backend

import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopArrivalsQuery
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleStatus
import io.allbus.core.model.flatMap
import io.allbus.core.model.map
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * 异构实时形态的宿主侧推导(docs/architecture.md §4):
 * 后端只暴露它「天然」的形状,信息缺口由宿主补齐——
 * - 请求 stop_arrivals 而后端只有 route_realtime(+route_detail):按 seq 推导;
 * - 请求 route_realtime 而后端只有 stop_arrivals:不可反推 → Unsupported(UI 降级隐藏角标区)。
 * 解析顺序:直接 op → 推导 → Unsupported。
 */
class CapabilityResolver(
    private val detailCache: RouteDetailCache,
) {

    suspend fun stopArrivals(
        backend: TransitBackend,
        query: StopArrivalsQuery,
    ): TransitOutcome<StopArrivals> {
        if (Capability.STOP_ARRIVALS in backend.manifest.capabilities) {
            return backend.stopArrivals(query.stopId, query.routeId, query.limit)
        }
        // 推导需要 route_realtime + route_detail;且必须知道线路(routeId=null 无法定位方向)
        if (Capability.ROUTE_REALTIME !in backend.manifest.capabilities ||
            Capability.ROUTE_DETAIL !in backend.manifest.capabilities
        ) {
            return TransitOutcome.Err(TransitError.Unsupported(Capability.STOP_ARRIVALS))
        }
        val routeId = query.routeId
            ?: return TransitOutcome.Err(TransitError.Unsupported(Capability.STOP_ARRIVALS, "推导需要指定 routeId"))
        return deriveArrivals(backend, routeId, query.stopId, query.limit)
    }

    suspend fun routeRealtime(
        backend: TransitBackend,
        routeId: RouteId,
        directionId: io.allbus.core.model.DirectionId,
    ): TransitOutcome<RouteRealtime> =
        if (Capability.ROUTE_REALTIME in backend.manifest.capabilities) {
            backend.routeRealtime(routeId, directionId)
        } else {
            TransitOutcome.Err(TransitError.Unsupported(Capability.ROUTE_REALTIME))
        }

    private suspend fun deriveArrivals(
        backend: TransitBackend,
        routeId: RouteId,
        stopId: StopId,
        limit: Int?,
    ): TransitOutcome<StopArrivals> = detailCache.getOrFetch(backend, routeId).flatMap { detail ->
        val directions = detail.directions.filter { it.stop(stopId) != null }
        if (directions.isEmpty()) {
            // 该线路不经过此站:对该线路而言是合法空
            return@flatMap TransitOutcome.Ok(
                StopArrivals(
                    // 无站点元数据时用 id 兜底展示,避免空站名
                    stop = StopSummary(stopId, name = stopId.raw, position = null),
                    routes = listOf(
                        RouteArrivals(detail.route, directionId = null, arrivals = emptyList()),
                    ),
                ),
            )
        }
        // 各方向并行取数;失败由首个 Err 归一(与 DirectionAssembler 语义一致)
        val perDirection: List<TransitOutcome<RouteArrivals>> = coroutineScope {
            directions.map { direction ->
                async {
                    backend.routeRealtime(routeId, direction.id).map { realtime ->
                        RouteArrivals(
                            route = detail.route,
                            directionId = direction.id,
                            arrivals = deriveDirectionArrivals(direction, realtime, stopId, limit),
                        )
                    }
                }
            }.awaitAll()
        }
        val firstError = perDirection.firstOrNull { it is TransitOutcome.Err }
        if (firstError != null) return@flatMap (firstError as TransitOutcome.Err).let { TransitOutcome.Err(it.error) }
        val okList = perDirection.filterIsInstance<TransitOutcome.Ok<RouteArrivals>>().map { it.value }
        TransitOutcome.Ok(
            StopArrivals(
                stop = StopSummary(stopId, directions.first().stop(stopId)!!.name, position = null),
                routes = okList,
            ),
        )
    }

    private fun deriveDirectionArrivals(
        direction: io.allbus.core.model.RouteDirection,
        realtime: RouteRealtime,
        stopId: StopId,
        limit: Int?,
    ): List<Arrival> {
        val stopSeq = direction.stop(stopId)!!.seq
        return realtime.vehicles
            .filter { v ->
                when (v.status) {
                    // 文档不变量:驶向该站的车必须还有剩余站数
                    VehicleStatus.MOVING -> v.atStopSeq > stopSeq
                    // 已停靠:只有正好在当前站才算「到站」
                    VehicleStatus.AT_STOP -> v.atStopSeq == stopSeq
                    VehicleStatus.OFFLINE -> false
                }
            }
            .sortedBy { it.atStopSeq }
            .map { v ->
                val vEta: Eta? = v.eta
                val eta: Eta = when {
                    vEta != null -> vEta
                    v.status == VehicleStatus.AT_STOP && v.atStopSeq == stopSeq -> Eta.AtStop
                    else -> Eta.Unknown
                }
                Arrival(
                    vehicleId = v.vehicleId,
                    vehicleLabel = v.label,
                    eta = eta,
                    stopsAway = v.atStopSeq - stopSeq,
                    occupancy = v.occupancy,
                    // 推导路径同样携带增强字段,否则 routeRealtime → stopArrivals 会静默丢失
                    congestion = v.congestion,
                    occupancyPercent = v.occupancyPercent,
                    vehiclePlate = v.licensePlate,
                    wheelchairAccessible = v.wheelchairAccessible,
                    carriages = v.carriages,
                )
            }
            .let { if (limit != null) it.take(limit) else it }
    }
}
