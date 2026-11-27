package io.allbus.core.data

import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/*
 * 「主站点」便捷层(docs/multi-backend.md §7.1)。
 *
 * 显式 site 的 API 在 TransitClient 本体上——那是完整接口。这里只是**省略 site 参数**的
 * 语法糖:解析出主站点后转调本体。单后端装载(以及尚未携带 site 的行/引用)用这层;
 * 一旦调用方知道自己在问哪个站点,应直接用带 ref 的本体方法。
 *
 * 为什么不做成成员重载:它们本质是"用默认值补一个参数",留在类里会让人误以为
 * 主站点是 TransitClient 的一等概念,也会把类无限撑大。扩展函数把这件事显式标成语法糖。
 */

/** 主站点线路目录;query 传 null 取全量。 */
suspend fun TransitClient.routeCatalog(query: String? = null): TransitOutcome<List<RouteSummary>> {
    val site = primarySite()
        ?: return TransitOutcome.Err(TransitError.Unsupported(Capability.ROUTE_CATALOG, "无激活后端"))
    return routeCatalog(site, query)
}

/** 主站点线路详情。 */
suspend fun TransitClient.route(routeId: RouteId): TransitOutcome<RouteDetail> {
    val site = primarySite()?.site
        ?: return TransitOutcome.Err(TransitError.Unsupported(Capability.ROUTE_DETAIL, "无激活后端"))
    return route(RouteRef(site, routeId))
}

/** 主站点站点到站。 */
fun TransitClient.observeStopArrivals(
    stopId: StopId,
    routeId: RouteId? = null,
    policy: RefreshPolicy? = null,
): Flow<Realtime<StopArrivals>> = flow {
    val site = primarySite()?.site
    if (site == null) {
        emit(Realtime.Error<StopArrivals>(TransitError.Unsupported(Capability.STOP_ARRIVALS, "无激活后端")))
        return@flow
    }
    emitAll(observeStopArrivals(StopRef(site, stopId), routeId, policy))
}

/** 主站点线路实时。 */
fun TransitClient.observeRouteRealtime(
    routeId: RouteId,
    directionId: DirectionId,
    policy: RefreshPolicy? = null,
): Flow<Realtime<RouteRealtime>> = flow {
    val site = primarySite()?.site
    if (site == null) {
        emit(Realtime.Error<RouteRealtime>(TransitError.Unsupported(Capability.ROUTE_REALTIME, "无激活后端")))
        return@flow
    }
    emitAll(observeRouteRealtime(RouteRef(site, routeId), directionId, policy))
}
