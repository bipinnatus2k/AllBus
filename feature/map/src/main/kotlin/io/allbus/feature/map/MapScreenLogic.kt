package io.allbus.feature.map

import android.content.Intent
import io.allbus.core.designsystem.semantic.StopRealtimeView
import io.allbus.core.model.DirectionId
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopId
import io.allbus.core.model.VehicleStatus

/** 距离文案数值格式化(纯函数可测):<1000 米取整米,≥1000 米保留一位公里。 */
internal fun formatDistance(meters: Double): String = when {
    !meters.isFinite() || meters < 0.0 -> "0"
    meters < 1_000.0 -> meters.toInt().toString()
    else -> String.format(java.util.Locale.US, "%.1f", meters / 1_000.0)
}

/** 打开外部地图导航:`geo:` VIEW chooser;无接收方时降级高德网页 URI(浏览器打开,不内嵌)。 */
internal fun openExternalNavigation(context: android.content.Context, position: GeoPoint, name: String) {
    val geoIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(geoNavigationUri(position, name)))
    val chooser = Intent.createChooser(geoIntent, null)
    if (chooser.resolveActivity(context.packageManager) != null) {
        context.startActivity(chooser)
        return
    }
    val fallback = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(amapNavigationUri(position, name)))
    context.startActivity(fallback)
}

/** 线路方向区间文案(纯函数):有 headsign 优先,否则起终点站名;单站回退站名。 */
internal fun routeDirectionLabel(direction: RouteDirection): String {
    val first = direction.stops.firstOrNull()?.name.orEmpty()
    val last = direction.headsign?.takeIf { it.isNotBlank() } ?: direction.stops.lastOrNull()?.name.orEmpty()
    return if (first == last || last.isBlank()) first else "$first → $last"
}

/** 下一站信息(纯函数):最近未过站的车辆所指站 + 其 ETA + 后续两辆 ETA 分钟。 */
internal data class RouteMapNextInfo(
    val nextStopId: StopId,
    val nextStopName: String,
    val nextSeq: Int,
    val eta: io.allbus.core.model.Eta?,
    val followingMinutes: List<Int>,
)

/**
 * 下一站推导(纯函数):
 * - 取非停运车辆中 `atStopSeq` 最小者(最近未过站的车),其 `atStopSeq` 对应站即下一站;
 *   无车 → null(卡片降级为「暂无车辆」)。
 * - ETA 取该车 eta(可缺省);后续分钟取其余车按 seq 的 `Eta.In` 分钟(最多 2 个,过滤无效)。
 */
internal fun routeMapNextInfo(direction: RouteDirection, realtime: RouteRealtime?): RouteMapNextInfo? {
    val vehicles = realtime?.vehicles.orEmpty().filter { it.status != VehicleStatus.OFFLINE }
    val nearest = vehicles.minByOrNull { it.atStopSeq } ?: return null
    val next = direction.stop(nearest.atStopSeq) ?: return null
    val following = vehicles
        .filter { it.vehicleId != nearest.vehicleId }
        .sortedBy { it.atStopSeq }
        .mapNotNull { (it.eta as? io.allbus.core.model.Eta.In)?.minutes?.takeIf { m -> m > 0 } }
        .take(2)
    return RouteMapNextInfo(
        nextStopId = next.stopId,
        nextStopName = next.name,
        nextSeq = next.seq,
        eta = nearest.eta,
        followingMinutes = following,
    )
}

/** 站点行右侧状态(纯函数):已过站 / 剩余站数 / 下一站标记。 */
internal sealed interface RouteMapStopSuffix {
    data object Passed : RouteMapStopSuffix

    data class Remaining(val count: Int) : RouteMapStopSuffix
}

/**
 * 站点后缀判定(纯函数):
 * - 有进行中车辆且该站 seq 小于最近车 seq → 已过站;
 * - 该站即下一站(seq == 最近车 seq)→ null(卡面由 ArrivalBadge 表达);
 * - 其余 → 剩余站数(seq - 最近车 seq);无车辆 → null。
 */
internal fun routeMapStopSuffix(
    seq: Int,
    view: StopRealtimeView,
    totalStops: Int,
    nextSeq: Int?,
): RouteMapStopSuffix? {
    if (view.buses.isNotEmpty()) return null // 有车到站语义,右侧走角标
    val ref = nextSeq ?: return null
    return when {
        seq < ref -> RouteMapStopSuffix.Passed
        seq == ref -> null
        else -> RouteMapStopSuffix.Remaining(seq - ref).takeIf { it.count in 1 until totalStops }
    }
}

/** 站点地图线路名(纯函数):按出现序去重保序。 */
internal fun stationMapLineNames(routes: List<RouteArrivals>): List<String> =
    routes.map { it.route.name }.filter { it.isNotBlank() }.distinct()

/** 站点地图可用方向(纯函数):按出现序去重,忽略无方向字段的线路。 */
internal fun stationMapDirectionIds(routes: List<RouteArrivals>): List<DirectionId> =
    routes.mapNotNull { it.directionId }.distinct()

/** 站点地图按选中方向过滤到站列表(纯函数):未选方向或方向失配回退全量。 */
internal fun visibleStationMapRoutes(routes: List<RouteArrivals>, selectedDirectionId: DirectionId?): List<RouteArrivals> {
    if (selectedDirectionId == null) return routes
    return routes.filter { it.directionId == selectedDirectionId }.ifEmpty { routes }
}

/** 站点地图换向(纯函数):按出现序循环选中下一方向;首次 null 落到首方向,无方向 → null。 */
internal fun nextStationMapDirection(current: DirectionId?, available: List<DirectionId>): DirectionId? {
    if (available.isEmpty()) return null
    val index = current?.let(available::indexOf) ?: -1
    return available[(index + 1) % available.size]
}

internal data class StationMapNextRow(val routeId: RouteId, val routeName: String, val arrival: io.allbus.core.model.Arrival)

/**
 * 站点地图精简到站行(纯函数):每条线路取首班,整体最多 3 行(设计三行);
 * 无到站的线路跳过(只显有车的行,降级)。
 */
internal fun stationMapNextRows(routes: List<RouteArrivals>): List<StationMapNextRow> =
    routes.mapNotNull { routeArrivals ->
        routeArrivals.arrivals.firstOrNull()?.let { arrival ->
            StationMapNextRow(routeArrivals.route.id, routeArrivals.route.name, arrival)
        }
    }.take(3)

/** 方向匹配(纯函数):按 directionId 命中;找不到回落首方向;无方向 → null。 */
internal fun resolveRouteMapDirection(
    directions: List<RouteDirection>,
    directionId: DirectionId?,
): RouteDirection? = directions.firstOrNull { it.id == directionId } ?: directions.firstOrNull()

/** marker id 解析(纯函数):`stop:<id>` / `vehicle:<id>` / `user` 等;格式外回 null。 */
internal fun parseMapMarkerId(markerId: String): Pair<String, String>? {
    val separator = markerId.indexOf(':')
    if (separator <= 0 || separator == markerId.lastIndex) return null
    return markerId.substring(0, separator) to markerId.substring(separator + 1)
}

/** geo 导航 URI(纯函数):`geo:lat,lng?q=lat,lng(站名)`,站名 URL 编码。 */
internal fun geoNavigationUri(position: GeoPoint, name: String): String {
    val latLng = "${position.lat},${position.lon}"
    val encodedName = percentEncodeQueryComponent(name)
    return "geo:$latLng?q=${percentEncodeQueryComponent(latLng)}($encodedName)"
}

/** 高德网页导航 URI(纯函数):`marker?position=lng,lat&name=...&callnative=0`(浏览器打开)。 */
internal fun amapNavigationUri(position: GeoPoint, name: String): String =
    "https://uri.amap.com/marker?position=${position.lon},${position.lat}&name=${percentEncodeQueryComponent(name)}&callnative=0"

/**
 * 查询组件百分号编码(纯函数,等价 `Uri.encode` 对本场景的编码口径):
 * 保留字母数字与 `-_.~`,其余按 UTF-8 字节 `%XX`;空格编 `%20`(不使用 `+`)。
 * 不用 `android.net.Uri` 以便纯 JVM 单测与宿主代码共用同一构造。
 */
internal fun percentEncodeQueryComponent(value: String): String {
    val hex = "0123456789ABCDEF"
    val out = StringBuilder(value.length)
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        val b = byte.toInt() and 0xFF
        val ch = b.toChar()
        if (isUnreservedQueryChar(ch)) {
            out.append(ch)
        } else {
            out.append('%').append(hex[b shr 4]).append(hex[b and 0x0F])
        }
    }
    return out.toString()
}

/** RFC 3986 未保留字符判定(字母数字与 `-_.~`) ,[percentEncodeQueryComponent] 的保留集。 */
private fun isUnreservedQueryChar(ch: Char): Boolean =
    ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '~'
