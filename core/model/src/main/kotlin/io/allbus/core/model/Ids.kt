package io.allbus.core.model

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

/**
 * 不透明标识符。后端(含插件)可能是 Int、GUID、GTFS id 或字符串拼接,
 * 接缝两侧一律以字符串流动,领域内不允许假设其格式(docs/architecture.md §3)。
 */
@Serializable
@JvmInline
value class RouteId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "RouteId 不能为空" }
    }

    override fun toString(): String = raw
}

@Serializable
@JvmInline
value class StopId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "StopId 不能为空" }
    }

    override fun toString(): String = raw
}

@Serializable
@JvmInline
value class DirectionId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "DirectionId 不能为空" }
    }

    override fun toString(): String = raw
}

@Serializable
@JvmInline
value class VehicleId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "VehicleId 不能为空" }
    }

    override fun toString(): String = raw
}

data class GeoPoint(val lat: Double, val lon: Double)

/**
 * 地理包围盒(多后端覆盖路由,docs/multi-backend.md §6.3)。
 * 字段顺序沿用 GeoJSON `[minLon, minLat, maxLon, maxLat]`——**经度在前**,与 [GeoPoint] 相反;
 * init 显式校验范围与 min≤max,经纬颠倒会在构造时失败而不是静默给出永空/永真的 contains。
 */
data class GeoBounds(
    val minLon: Double,
    val minLat: Double,
    val maxLon: Double,
    val maxLat: Double,
) {
    init {
        require(minLon in -180.0..180.0 && maxLon in -180.0..180.0) { "经度必须在 [-180,180]: $minLon..$maxLon" }
        require(minLat in -90.0..90.0 && maxLat in -90.0..90.0) { "纬度必须在 [-90,90]: $minLat..$maxLat" }
        require(minLon <= maxLon) { "minLon 不能大于 maxLon(注意 bounds 经度在前)" }
        require(minLat <= maxLat) { "minLat 不能大于 maxLat(注意 bounds 经度在前)" }
    }

    fun contains(point: GeoPoint): Boolean =
        point.lon in minLon..maxLon && point.lat in minLat..maxLat

    /**
     * 面积(平方度)。只用于「包含同一点的后端里谁更具体」的排序,不做真实面积换算
     * (经度收缩不修正——跨中高纬度的相对比较仍是单调的,足够用作优先级)。
     */
    val areaDeg2: Double get() = (maxLon - minLon) * (maxLat - minLat)
}

private const val EARTH_RADIUS_METERS = 6_371_000.0

/** 大圆距离(haversine,米);附近站点排序用。 */
fun GeoPoint.distanceMetersTo(other: GeoPoint): Double {
    val dLat = Math.toRadians(other.lat - lat)
    val dLon = Math.toRadians(other.lon - lon)
    val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(lat)) * cos(Math.toRadians(other.lat)) * sin(dLon / 2).pow(2)
    return EARTH_RADIUS_METERS * 2 * atan2(sqrt(a), sqrt(1 - a))
}
