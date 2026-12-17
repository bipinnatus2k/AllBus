package io.allbus.feature.map

import io.allbus.core.model.GeoPoint

/** 地图瓦片来源:OSM(WGS-84)或高德(GCJ-02)。 */
enum class MapTileProvider { OSM, AMAP }

/** 地图标记类型,决定 JS 侧 `L.divIcon` 的样式。 */
enum class MarkerKind { STOP, VEHICLE, STATION, USER }

/**
 * 单个地图标记。
 *
 * [position] 是 WGS-84 领域坐标;经 [toScene] 构建场景时,`provider == AMAP` 会统一转换一次到 GCJ-02。
 * [id] 约定:`stop:<stopId>`、`vehicle:<vehicleId>`、`user`;点击时通过 JS 桥原样回传。
 */
data class MapMarker(
    val id: String,
    val position: GeoPoint,
    val kind: MarkerKind,
    val label: String? = null,
    val highlighted: Boolean = false,
)

/** 折线,点序列为 WGS-84(与 [MapMarker.position] 同一坐标系,场景构建时统一转换)。 */
data class MapPolyline(val points: List<GeoPoint>)

/**
 * 地图场景描述。
 *
 * 约定:构建函数([buildRouteScene]/[buildStationScene]/[buildNearbyScene])返回的实例已经按
 * [provider] 做过坐标转换(AMAP → GCJ-02);[toJson] 直接序列化当前坐标,不再二次转换。
 * [fitBounds] 为 true 时 JS 自动 fit 到 markers/polylines(空几何回退 center/默认中心);
 * 为 false 时使用 [center] + [zoom]。
 */
data class MapScene(
    val provider: MapTileProvider = MapTileProvider.OSM,
    val markers: List<MapMarker> = emptyList(),
    val polylines: List<MapPolyline> = emptyList(),
    val fitBounds: Boolean = true,
    val center: GeoPoint? = null,
    val zoom: Int = 15,
)
