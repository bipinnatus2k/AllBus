package io.allbus.feature.stationdetail

import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId

/** 站点摘要卡线路徽章名:按出现序去重、忽略空白。 */
internal fun stationSummaryRouteNames(routes: List<RouteArrivals>): List<String> =
    routes.map { it.route.name }.filter { it.isNotBlank() }.distinct()

/** 站点详情「提醒」目标:当前上下文线路(或当前到站列表首条线路)与展示名。 */
internal data class StationAlertTarget(
    val routeId: RouteId,
    val routeName: String,
)

/**
 * 站点页可切换的方向集合:有 routeId 上下文时只取该线路的方向,
 * 否则取当前到站列表的全部方向;无 directionId 的后端返回空(换向键禁用)。
 */
internal fun stationDirectionIds(routes: List<RouteArrivals>, routeId: RouteId?): List<DirectionId> =
    routes.asSequence()
        .filter { routeId == null || it.route.id == routeId }
        .mapNotNull { it.directionId }
        .distinct()
        .toList()

/** 换向:按到站列表顺序循环选中下一方向;首次(null)落到第一个方向。 */
internal fun nextStationDirection(current: DirectionId?, available: List<DirectionId>): DirectionId? {
    if (available.isEmpty()) return null
    val currentIndex = current?.let(available::indexOf) ?: -1
    return available[(currentIndex + 1) % available.size]
}

/** 按选中方向过滤到站列表;未选方向保持原列表,方向失配时回退原列表避免空白。 */
internal fun visibleRouteArrivals(
    routes: List<RouteArrivals>,
    selectedDirectionId: DirectionId?,
): List<RouteArrivals> {
    if (selectedDirectionId == null) return routes
    return routes.filter { it.directionId == selectedDirectionId }.ifEmpty { routes }
}

/**
 * 站点提醒目标解析:优先进入时的 routeId 上下文;否则取当前方向过滤后的首条到站线路;
 * 到站数据尚未就绪时返回 null(提醒入口禁用)。
 */
internal fun stationAlertTarget(
    routes: List<RouteArrivals>,
    routeId: RouteId?,
    selectedDirectionId: DirectionId?,
): StationAlertTarget? {
    val chosen = routeId?.let { id -> routes.firstOrNull { it.route.id == id } }
        ?: visibleRouteArrivals(routes, selectedDirectionId).firstOrNull()
    return chosen?.let { StationAlertTarget(routeId = it.route.id, routeName = it.route.name) }
}
