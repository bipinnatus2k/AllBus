package io.allbus.feature.map

import kotlin.math.round
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** 坐标序列化精度:小数点后 6 位(约 0.1m),足够地图绘制且显著缩短桥接 JSON。 */
private const val COORD_SCALE = 1_000_000.0

/**
 * 序列化为 JS `renderScene(json)` 消费的 JSON 字符串:
 * ```
 * {
 *   "provider": "OSM" | "AMAP",
 *   "markers": [{"id","lat","lng","kind","label","highlighted"}],
 *   "polylines": [[[lat, lng], ...]],
 *   "fitBounds": true,
 *   "center": {"lat","lng"} | null,
 *   "zoom": 15
 * }
 * ```
 * 坐标已由场景构建统一转换;此处只做 6 位小数取整。
 */
fun MapScene.toJson(): String = buildJsonObject {
    put("provider", provider.name)
    putJsonArray("markers") {
        markers.forEach { marker ->
            addJsonObject {
                put("id", marker.id)
                put("lat", roundedCoord(marker.position.lat))
                put("lng", roundedCoord(marker.position.lon))
                put("kind", marker.kind.name)
                put("label", marker.label?.let(::JsonPrimitive) ?: JsonNull)
                put("highlighted", marker.highlighted)
            }
        }
    }
    putJsonArray("polylines") {
        polylines.forEach { polyline ->
            addJsonArray {
                polyline.points.forEach { point ->
                    addJsonArray {
                        add(JsonPrimitive(roundedCoord(point.lat)))
                        add(JsonPrimitive(roundedCoord(point.lon)))
                    }
                }
            }
        }
    }
    put("fitBounds", fitBounds)
    val currentCenter = center
    if (currentCenter == null) {
        put("center", JsonNull)
    } else {
        putJsonObject("center") {
            put("lat", roundedCoord(currentCenter.lat))
            put("lng", roundedCoord(currentCenter.lon))
        }
    }
    put("zoom", zoom)
}.toString()

internal fun roundedCoord(value: Double): Double {
    if (!value.isFinite()) return 0.0
    val scaled = round(value * COORD_SCALE) / COORD_SCALE
    return if (scaled == 0.0) 0.0 else scaled
}

/** 把 Kotlin 字符串转成安全的 JS 字符串字面量(含引号),用于 evaluateJavascript 注入文案。 */
internal fun jsStringLiteral(value: String): String = JsonPrimitive(value).toString()
