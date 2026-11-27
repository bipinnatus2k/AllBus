package io.allbus.core.backend

import io.allbus.core.model.GeoPoint
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 城市目录解码(docs/multi-backend.md §6.1):信封/坐标成对/上限。 */
class ProtocolCodecCityDirectorySpec {

    private val codec = ProtocolCodec()

    private fun envelope(cities: kotlinx.serialization.json.JsonArray): JsonObject = buildJsonObject {
        put("v", 1)
        put("ok", true)
        put(
            "data",
            buildJsonObject { put("cities", cities) },
        )
    }

    private fun city(
        id: String,
        name: String,
        region: String? = null,
        lat: Double? = null,
        lon: Double? = null,
    ) = buildJsonObject {
        put("id", id)
        put("name", name)
        region?.let { put("region", it) }
        lat?.let { put("lat", it) }
        lon?.let { put("lon", it) }
    }

    @Test
    fun `完整目录_解析id名称区划与中心`() {
        val raw = envelope(
            buildJsonArray {
                add(city("034", "上海", "上海市", 31.2304, 121.4737))
                add(city("010", "北京", "北京市"))
            },
        )
        val cities = (codec.cityDirectory(raw, "agg") as TransitOutcome.Ok).value
        assertEquals(2, cities.size)
        assertEquals("034", cities[0].id)
        assertEquals("上海市", cities[0].region)
        assertEquals(GeoPoint(31.2304, 121.4737), cities[0].center)
        assertNull("无坐标项 center 应为 null", cities[1].center)
    }

    @Test
    fun `坐标只给一个_center为null_不拿0兜底`() {
        val raw = envelope(
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("id", "a")
                        put("name", "A")
                        put("lat", 31.2)
                    },
                )
                add(
                    buildJsonObject {
                        put("id", "b")
                        put("name", "B")
                        put("lon", 121.4)
                    },
                )
            },
        )
        val cities = (codec.cityDirectory(raw, "agg") as TransitOutcome.Ok).value
        assertNull(cities[0].center)
        assertNull(cities[1].center)
    }

    @Test
    fun `空区划串_归一为null`() {
        val raw = envelope(buildJsonArray { add(city("a", "A", region = "  ")) })
        val cities = (codec.cityDirectory(raw, "agg") as TransitOutcome.Ok).value
        assertNull(cities[0].region)
    }

    @Test
    fun `缺cities字段_Parse`() {
        val raw = buildJsonObject {
            put("v", 1)
            put("ok", true)
            put("data", buildJsonObject { })
        }
        assertTrue((codec.cityDirectory(raw, "agg") as? TransitOutcome.Err)?.error is TransitError.Parse)
    }

    @Test
    fun `空目录是合法结果`() {
        val cities = (codec.cityDirectory(envelope(buildJsonArray { }), "agg") as TransitOutcome.Ok).value
        assertTrue(cities.isEmpty())
    }

    @Test
    fun `超过上限_Parse并提示分页`() {
        val raw = envelope(
            buildJsonArray {
                repeat(5_001) { add(city("id$it", "城市$it")) }
            },
        )
        val err = (codec.cityDirectory(raw, "agg") as? TransitOutcome.Err)?.error
        assertTrue(err is TransitError.Parse)
        assertTrue("应提示分页: ${err?.message}", err?.message?.contains("5000") == true)
    }

    @Test
    fun `ok为false_错误码透传`() {
        val raw = Json.parseToJsonElement(
            """{"v":1,"ok":false,"error":{"code":"network","message":"上游 503"}}""",
        ) as JsonObject
        assertTrue((codec.cityDirectory(raw, "agg") as? TransitOutcome.Err)?.error is TransitError.Network)
    }

    @Test
    fun `信封版本不符_Parse`() {
        val raw = buildJsonObject {
            put("v", 99)
            put("ok", true)
            put("data", buildJsonObject { put("cities", buildJsonArray { }) })
        }
        assertTrue((codec.cityDirectory(raw, "agg") as? TransitOutcome.Err)?.error is TransitError.Parse)
    }
}
