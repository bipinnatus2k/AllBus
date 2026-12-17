package io.allbus.feature.map

import io.allbus.core.model.GeoPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * WGS-84 → GCJ-02 火星坐标转换(高德/腾讯瓦片使用的坐标系)。
 *
 * 规则:
 * - 项目领域坐标([io.allbus.core.model.GeoPoint])一律 WGS-84;高德瓦片是 GCJ-02,
 *   因此 `provider == AMAP` 的场景在交给 JS 前统一经本函数转换一次。
 * - 中国大陆范围外(标准 outOfChina 矩形)原样返回;非法/越界/非有限值同样原样返回。
 * - 纯函数、无副作用,可单测。
 */
fun wgs84ToGcj02(point: GeoPoint): GeoPoint {
    if (!point.lat.isFinite() || !point.lon.isFinite()) return point
    if (point.lat !in -90.0..90.0 || point.lon !in -180.0..180.0) return point
    if (outOfChina(point.lat, point.lon)) return point

    val dLat = transformLat(point.lon - 105.0, point.lat - 35.0)
    val dLon = transformLon(point.lon - 105.0, point.lat - 35.0)
    val radLat = point.lat / 180.0 * PI
    val magicSin = sin(radLat)
    val magic = 1.0 - EE * magicSin * magicSin
    val sqrtMagic = sqrt(magic)
    val latDelta = (dLat * 180.0) / ((A * (1.0 - EE)) / (magic * sqrtMagic) * PI)
    val lonDelta = (dLon * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
    return GeoPoint(point.lat + latDelta, point.lon + lonDelta)
}

/** 标准中国范围判定:矩形外(境外)不做偏移。 */
internal fun outOfChina(lat: Double, lon: Double): Boolean =
    lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271

private fun transformLat(x: Double, y: Double): Double {
    var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
    ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
    ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
    ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
    return ret
}

private fun transformLon(x: Double, y: Double): Double {
    var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
    ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
    ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
    ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
    return ret
}

// 克拉索夫斯基椭球参数(GCJ-02 标准算法常量)
private const val A = 6_378_245.0
private const val EE = 0.006_693_421_622_965_943
