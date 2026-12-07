package io.allbus.core.backend

import io.allbus.core.model.Capability
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("TooManyFunctions") // 测试类按夹具排列组织,函数数自然超限
class PluginManifestParserSpec {

    private val parser = PluginManifestParser()

    private fun validManifestJson(): kotlinx.serialization.json.JsonObject = buildJsonObject {
        put("id", "io.allbus.reference")
        put("name", "参考后端")
        put("version", "1.0.0")
        put("protocol", Negotiation.HOST_PROTOCOL)
        put(
            "capabilities",
            buildJsonArray {
                add(JsonPrimitive("route_catalog"))
                add(JsonPrimitive("stop_arrivals"))
                add(JsonPrimitive("mystery_op"))
            },
        )
        put(
            "pollHintSeconds",
            buildJsonObject {
                put("stop_arrivals", 10)
                put("unknown_cap", 99)
            },
        )
        put("net", buildJsonArray { add(JsonPrimitive("http://localhost:8080/*")) })
        put(
            "settings",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("key", "endpoint")
                        put("title", "API 地址")
                        put("kind", "ENDPOINT")
                        put("required", true)
                    },
                )
                add(
                    buildJsonObject {
                        put("key", "weird")
                        put("kind", "BIOMETRIC")
                    },
                )
                add(
                    buildJsonObject {
                        put("key", "password")
                        put("title", "密码")
                        put("kind", "SECRET")
                        put("required", true)
                    },
                )
            },
        )
        put("entry", "main.js")
    }

    @Test
    fun `解析_未知能力剔除_其余字段映射`() {
        val m = parser.parse(validManifestJson()).getOrNull()!!
        assertEquals(BackendId("io.allbus.reference"), m.id)
        assertEquals(EngineKind.QUICKJS, m.engine)
        assertEquals(2, m.capabilities.size)
        assertTrue(Capability.ROUTE_CATALOG in m.capabilities)
        assertEquals(10, m.pollHintSeconds[Capability.STOP_ARRIVALS])
        assertEquals(1, m.netAllowlist.size)
        assertEquals(2, m.settings.size) // weird kind 被剔除
        assertEquals(SettingKind.SECRET, m.settings.last().kind)
        assertTrue(m.settings.first().required)
        assertEquals(1, m.minHostApi)
    }

    @Test
    fun `能力全未知或缺失_解析失败`() {
        val bad = buildJsonObject {
            put("id", "x")
            put("name", "x")
            put("version", "1")
            put("protocol", Negotiation.HOST_PROTOCOL)
            put("capabilities", buildJsonArray { add(JsonPrimitive("mystery")) })
        }
        assertTrue(parser.parse(bad).errorOrNull() is io.allbus.core.model.TransitError.Parse)
    }

    @Test
    fun `缺 id_解析失败`() {
        val bad = buildJsonObject {
            put("name", "x")
            put("version", "1")
            put("protocol", Negotiation.HOST_PROTOCOL)
            put("capabilities", buildJsonArray { add(JsonPrimitive("notices")) })
        }
        assertTrue(parser.parse(bad).errorOrNull() is io.allbus.core.model.TransitError.Parse)
    }

    @Test
    fun `pollHint非正数_被剔除`() {
        val base = validManifestJson().toMutableMap()
        base["pollHintSeconds"] = buildJsonObject {
            put("stop_arrivals", 0)
            put("route_realtime", -5)
        }
        val manifest = parser.parse(kotlinx.serialization.json.JsonObject(base)).getOrNull()!!
        assertTrue(manifest.pollHintSeconds.isEmpty())
    }

    @Test
    fun `id为点或点点_解析失败`() {
        listOf(".", "..", "../x").forEach { badId ->
            val base = validManifestJson().toMutableMap()
            base["id"] = JsonPrimitive(badId)
            assertTrue(
                "id=$badId 应被拒绝",
                parser.parse(kotlinx.serialization.json.JsonObject(base)).errorOrNull()
                    is io.allbus.core.model.TransitError.Parse,
            )
        }
    }

    @Test
    fun `entry路径非法_解析失败`() {
        val base = validManifestJson().toMutableMap()
        base["entry"] = JsonPrimitive("../../evil.js")
        assertTrue(
            parser.parse(kotlinx.serialization.json.JsonObject(base)).errorOrNull()
                is io.allbus.core.model.TransitError.Parse,
        )
    }

    @Test
    fun `minHostApi 缺省为1_显式覆盖生效`() {
        val base = validManifestJson().toMutableMap()
        base["minHostApi"] = kotlinx.serialization.json.JsonPrimitive(2)
        assertEquals(2, parser.parse(kotlinx.serialization.json.JsonObject(base)).getOrNull()!!.minHostApi)
    }

    // ── 协议族派生(gtfs-native.md §6.2):engine 由族派生,未知族 → NATIVE(绝不进 QuickJS 路径) ──

    private fun gtfsManifestJson(): kotlinx.serialization.json.JsonObject = buildJsonObject {
        put("id", "io.allbus.gtfs.mini")
        put("name", "Mini 城市")
        put("version", "1.0.0")
        put("protocol", "allbus.gtfs/1")
        put("static", buildJsonObject { put("url", "https://example.org/gtfs.zip") })
        put("attribution", "Data: Example")
    }

    @Test
    fun `gtfs 族_engine派生NATIVE_declaration捕获_entry可空`() {
        val raw = gtfsManifestJson()
        val m = parser.parse(raw).getOrNull()!!
        assertEquals(EngineKind.NATIVE, m.engine)
        // declaration = 完整原文,core 不解读,由工厂解读
        assertEquals(raw, m.declaration)
        assertEquals(null, m.entry)
        // capabilities 由工厂派生,解析器不要求
        assertEquals(0, m.capabilities.size)
    }

    @Test
    fun `gtfs 族声明entry_必须js_否则Parse`() {
        val base = gtfsManifestJson().toMutableMap()
        base["entry"] = JsonPrimitive("hooks.js")
        assertEquals("hooks.js", parser.parse(kotlinx.serialization.json.JsonObject(base)).getOrNull()!!.entry)

        val bad = gtfsManifestJson().toMutableMap()
        bad["entry"] = JsonPrimitive("hooks.txt")
        assertTrue(parser.parse(kotlinx.serialization.json.JsonObject(bad)).errorOrNull() != null)
    }

    @Test
    fun `未知协议族_engine派生NATIVE_协商必然Disabled_永不进QuickJS`() {
        val base = gtfsManifestJson().toMutableMap()
        base["protocol"] = JsonPrimitive("allbus.mystery/1")
        val m = parser.parse(kotlinx.serialization.json.JsonObject(base)).getOrNull()!!
        assertEquals(EngineKind.NATIVE, m.engine)
        val state = Negotiation.negotiate(m)
        assertTrue(state is BackendState.Disabled)
    }

    @Test
    fun `gtfs 族声明capabilities_透传由工厂校验_不拒解析`() {
        val base = gtfsManifestJson().toMutableMap()
        base["capabilities"] = buildJsonArray { add(JsonPrimitive("route_catalog")) }
        val m = parser.parse(kotlinx.serialization.json.JsonObject(base)).getOrNull()!!
        assertEquals(1, m.capabilities.size)
    }

    // ── scope / city(docs/multi-backend.md §6.2/§6.3) ──

    @Test
    fun `scope_bounds数组写法_经纬度按GeoJSON顺序`() {
        val base = validManifestJson().toMutableMap()
        base["scope"] = buildJsonObject {
            put("city", "埃乌克")
            put("region", "瓦尔米亚-马祖里")
            put(
                "bounds",
                buildJsonArray {
                    add(JsonPrimitive(22.30))
                    add(JsonPrimitive(53.78))
                    add(JsonPrimitive(22.42))
                    add(JsonPrimitive(53.86))
                },
            )
        }
        val scope = parser.parse(kotlinx.serialization.json.JsonObject(base)).getOrNull()!!.scope
        assertEquals("埃乌克", scope.city)
        assertEquals("瓦尔米亚-马祖里", scope.region)
        val bounds = scope.bounds!!
        assertEquals(22.30, bounds.minLon, 1e-9)
        assertEquals(53.78, bounds.minLat, 1e-9)
        assertTrue(bounds.contains(io.allbus.core.model.GeoPoint(53.82, 22.36)))
    }

    @Test
    fun `scope_bounds对象写法_等价于数组`() {
        val base = validManifestJson().toMutableMap()
        base["scope"] = buildJsonObject {
            put(
                "bounds",
                buildJsonObject {
                    put("minLon", 22.30)
                    put("minLat", 53.78)
                    put("maxLon", 22.42)
                    put("maxLat", 53.86)
                },
            )
        }
        val bounds = parser.parse(kotlinx.serialization.json.JsonObject(base)).getOrNull()!!.scope.bounds!!
        assertEquals(22.42, bounds.maxLon, 1e-9)
        assertEquals(53.86, bounds.maxLat, 1e-9)
    }

    @Test
    fun `scope_bounds经纬颠倒_解析失败`() {
        val base = validManifestJson().toMutableMap()
        // 把 (lat, lon) 顺序写进 bounds → 纬度 121 越界
        base["scope"] = buildJsonObject {
            put(
                "bounds",
                buildJsonArray {
                    add(JsonPrimitive(31.23))
                    add(JsonPrimitive(121.47))
                    add(JsonPrimitive(31.24))
                    add(JsonPrimitive(121.48))
                },
            )
        }
        assertTrue(
            parser.parse(kotlinx.serialization.json.JsonObject(base)).errorOrNull()
                is io.allbus.core.model.TransitError.Parse,
        )
    }

    @Test
    fun `scope_bounds缺字段或非四元_解析失败`() {
        val wrongSize = validManifestJson().toMutableMap()
        wrongSize["scope"] = buildJsonObject {
            put(
                "bounds",
                buildJsonArray {
                    add(JsonPrimitive(22.30))
                    add(JsonPrimitive(53.78))
                },
            )
        }
        assertTrue(parser.parse(kotlinx.serialization.json.JsonObject(wrongSize)).errorOrNull() != null)

        val missingKey = validManifestJson().toMutableMap()
        missingKey["scope"] = buildJsonObject {
            put(
                "bounds",
                buildJsonObject {
                    put("minLon", 22.30)
                    put("minLat", 53.78)
                    put("maxLon", 22.42)
                },
            )
        }
        assertTrue(parser.parse(kotlinx.serialization.json.JsonObject(missingKey)).errorOrNull() != null)
    }

    @Test
    fun `scope缺省_为空Scope`() {
        val m = parser.parse(validManifestJson()).getOrNull()!!
        assertEquals(null, m.scope.city)
        assertEquals(null, m.scope.bounds)
    }

    @Test
    fun `city块_param指向settings键_解析成功`() {
        val base = validManifestJson().toMutableMap()
        base["city"] = buildJsonObject { put("param", "endpoint") }
        val m = parser.parse(kotlinx.serialization.json.JsonObject(base)).getOrNull()!!
        assertEquals("endpoint", m.cityParam)
    }

    @Test
    fun `city块_param不在settings_解析失败`() {
        val base = validManifestJson().toMutableMap()
        base["city"] = buildJsonObject { put("param", "cityId") }
        assertTrue(
            parser.parse(kotlinx.serialization.json.JsonObject(base)).errorOrNull()
                is io.allbus.core.model.TransitError.Parse,
        )
    }

    @Test
    fun `city块缺省_cityParam为null`() {
        assertEquals(null, parser.parse(validManifestJson()).getOrNull()!!.cityParam)
    }
}
