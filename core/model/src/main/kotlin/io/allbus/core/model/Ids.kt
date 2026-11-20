package io.allbus.core.model

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 不透明标识符。后端(含插件)可能是 Int、GUID、GTFS id 或字符串拼接,
 * 接缝两侧一律以字符串流动,领域内不允许假设其格式(docs/architecture.md §3)。
 */
@JvmInline
value class RouteId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "RouteId 不能为空" }
    }

    override fun toString(): String = raw
}

@JvmInline
value class StopId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "StopId 不能为空" }
    }

    override fun toString(): String = raw
}

@JvmInline
value class DirectionId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "DirectionId 不能为空" }
    }

    override fun toString(): String = raw
}

@JvmInline
value class VehicleId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "VehicleId 不能为空" }
    }

    override fun toString(): String = raw
}

data class GeoPoint(val lat: Double, val lon: Double)

private const val EARTH_RADIUS_METERS = 6_371_000.0

/** 大圆距离(haversine,米);附近站点排序用。 */
fun GeoPoint.distanceMetersTo(other: GeoPoint): Double {
    val dLat = Math.toRadians(other.lat - lat)
    val dLon = Math.toRadians(other.lon - lon)
    val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(lat)) * cos(Math.toRadians(other.lat)) * sin(dLon / 2).pow(2)
    return EARTH_RADIUS_METERS * 2 * atan2(sqrt(a), sqrt(1 - a))
}
