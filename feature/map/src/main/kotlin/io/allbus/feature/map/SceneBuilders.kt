package io.allbus.feature.map

import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopId

/** 附近场景的站点输入(与 `client.stopNearbyFanout` 的 StopHit 解耦,由页面映射)。 */
data class MapStopPoint(
    val stopId: String,
    val name: String,
    val position: GeoPoint,
    val distanceMeters: Double? = null,
)

/**
 * 统一构造 [MapScene]:当 [provider] 为 [MapTileProvider.AMAP] 时,把 markers/polylines/center
 * 的 WGS-84 坐标一次性转换为 GCJ-02;OSM 原样保留。构建场景请优先走本函数,避免漏转或重复转。
 */
fun toScene(
    provider: MapTileProvider,
    markers: List<MapMarker> = emptyList(),
    polylines: List<MapPolyline> = emptyList(),
    fitBounds: Boolean = true,
    center: GeoPoint? = null,
    zoom: Int = 15,
): MapScene {
    val transform: (GeoPoint) -> GeoPoint = when (provider) {
        MapTileProvider.OSM -> { point -> point }
        MapTileProvider.AMAP -> ::wgs84ToGcj02
    }
    return MapScene(
        provider = provider,
        markers = markers.map { marker -> marker.copy(position = transform(marker.position)) },
        polylines = polylines.map { polyline -> MapPolyline(polyline.points.map(transform)) },
        fitBounds = fitBounds,
        center = center?.let(transform),
        zoom = zoom,
    )
}

/**
 * 线路场景:
 * - 折线:`direction.stops.mapNotNull { it.position }`(位置缺失站点跳过折线);
 * - 站点 marker id `stop:<stopId>`,仅 position 非空才画,`highlighted = (stopId == selectedStopId)`;
 * - 车辆 marker id `vehicle:<vehicleId>`,仅 [io.allbus.core.model.BusOnRoute.position] 非空才画。
 */
fun buildRouteScene(
    direction: RouteDirection,
    realtime: RouteRealtime?,
    provider: MapTileProvider,
    selectedStopId: StopId? = null,
): MapScene {
    val stopMarkers = direction.stops.mapNotNull { stop ->
        stop.position?.let { position ->
            MapMarker(
                id = "stop:${stop.stopId.raw}",
                position = position,
                kind = MarkerKind.STOP,
                label = stop.name,
                highlighted = selectedStopId != null && stop.stopId == selectedStopId,
            )
        }
    }
    val vehicleMarkers = realtime?.vehicles.orEmpty().mapNotNull { vehicle ->
        vehicle.position?.let { position ->
            MapMarker(
                id = "vehicle:${vehicle.vehicleId.raw}",
                position = position,
                kind = MarkerKind.VEHICLE,
                label = vehicle.label,
            )
        }
    }
    val polylinePoints = direction.stops.mapNotNull { it.position }
    val polylines = if (polylinePoints.isNotEmpty()) listOf(MapPolyline(polylinePoints)) else emptyList()
    val markers = stopMarkers + vehicleMarkers
    return toScene(
        provider = provider,
        markers = markers,
        polylines = polylines,
        fitBounds = markers.isNotEmpty() || polylines.isNotEmpty(),
        center = null,
    )
}

/**
 * 单站场景(站点详情地图开启态):主站 `STATION` marker(id `station`,高亮),
 * 可选附近站 `STOP` marker(id `nearby:<index>`)。[position] 为空时主站不画,仍可画附近站。
 */
fun buildStationScene(
    stopName: String,
    position: GeoPoint?,
    nearby: List<GeoPoint> = emptyList(),
    provider: MapTileProvider,
): MapScene {
    val markers = buildList {
        if (position != null) {
            add(
                MapMarker(
                    id = "station",
                    position = position,
                    kind = MarkerKind.STATION,
                    label = stopName,
                    highlighted = true,
                ),
            )
        }
        nearby.forEachIndexed { index, point ->
            add(MapMarker(id = "nearby:$index", position = point, kind = MarkerKind.STOP))
        }
    }
    return toScene(
        provider = provider,
        markers = markers,
        polylines = emptyList(),
        fitBounds = markers.isNotEmpty(),
        center = position ?: nearby.firstOrNull(),
    )
}

/**
 * 附近场景:用户位置 marker id `user`(kind USER),站点 marker id `stop:<stopId>`(kind STOP)。
 */
fun buildNearbyScene(
    user: GeoPoint?,
    stops: List<MapStopPoint>,
    provider: MapTileProvider,
): MapScene {
    val markers = buildList {
        if (user != null) {
            add(MapMarker(id = "user", position = user, kind = MarkerKind.USER))
        }
        stops.forEach { stop ->
            add(
                MapMarker(
                    id = "stop:${stop.stopId}",
                    position = stop.position,
                    kind = MarkerKind.STOP,
                    label = stop.name,
                ),
            )
        }
    }
    return toScene(
        provider = provider,
        markers = markers,
        polylines = emptyList(),
        fitBounds = markers.isNotEmpty(),
        center = user ?: stops.firstOrNull()?.position,
    )
}
