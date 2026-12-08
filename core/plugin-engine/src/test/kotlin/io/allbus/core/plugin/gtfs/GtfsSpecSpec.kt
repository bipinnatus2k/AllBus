package io.allbus.core.plugin.gtfs

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.SettingKind
import io.allbus.core.backend.SettingSpec
import io.allbus.core.model.Capability
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** gtfs 声明块校验与派生(docs/gtfs-native.md §5):派生即真相;不支持字段 Parse 报「不生效」。 */
class GtfsSpecSpec {

    private fun manifest(json: String): BackendManifest {
        val obj = Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
        val parser = io.allbus.core.backend.PluginManifestParser()
        return parser.parse(obj).getOrNull()!!
    }

    private fun spec(json: String): GtfsSpec {
        val m = manifest(json)
        val err = GtfsSpec.validate(m).errorOrNull()
        if (err != null) error("validate 失败: ${err.message}")
        return GtfsSpec.ofOutcome(m).getOrNull()!!
    }

    private val minimal = """
        {"id":"io.allbus.gtfs.mini","name":"Mini","version":"1.0.0","protocol":"allbus.gtfs/1",
         "static":{"url":"https://example.org/gtfs.zip"}}
    """.trimIndent()

    @Test
    fun `最小声明_派生基础六能力`() {
        val s = spec(minimal)
        assertEquals("https://example.org/gtfs.zip", s.staticUrl)
        assertEquals(
            setOf(
                Capability.ROUTE_CATALOG,
                Capability.ROUTE_DETAIL,
                Capability.STOP_ARRIVALS,
                Capability.STOP_SEARCH,
                Capability.STOP_NEARBY,
                // 静态包是否含层级/路径在摄入前未知:始终派生,UI 按 StationInfo 空区块隐藏
                Capability.STATION_DETAIL,
            ),
            s.derivedCaps,
        )
        assertTrue(s.feeds.isEmpty())
        assertNull(s.attribution)
    }

    private fun assertNull(x: String?) = org.junit.Assert.assertNull(x)

    @Test
    fun `feeds_kind派生能力_缺kind视为all`() {
        val s =
            spec(
                """
            {"id":"g","name":"g","version":"1","protocol":"allbus.gtfs/1",
             "static":{"url":"https://a.org/static.zip"},
             "feeds":[{"url":"https://a.org/vp.pb","kind":"vehicle_positions"},
                      {"url":"https://a.org/alerts.pb","kind":"alerts"}]}
                """.trimIndent(),
            )
        assertTrue(Capability.ROUTE_REALTIME in s.derivedCaps)
        assertTrue(Capability.NOTICES in s.derivedCaps)
        assertTrue(Capability.NOTICE_SCOPES in s.derivedCaps)
        assertEquals(2, s.feeds.size)

        val merged =
            spec(
                """
            {"id":"g","name":"g","version":"1","protocol":"allbus.gtfs/1",
             "static":{"url":"https://a.org/static.zip"},
             "feeds":[{"url":"https://a.org/rt.pb"}]}
                """.trimIndent(),
            )
        assertTrue(Capability.ROUTE_REALTIME in merged.derivedCaps)
        assertTrue(Capability.NOTICES in merged.derivedCaps) // 缺 kind = all
        assertTrue(Capability.NOTICE_SCOPES in merged.derivedCaps)
        assertEquals(15, merged.pollHints[Capability.ROUTE_REALTIME])
        assertEquals(15, merged.pollHints[Capability.STOP_ARRIVALS])
        assertEquals(300, merged.pollHints[Capability.NOTICES])
    }

    @Test
    fun `无alerts_feed不派生公告作用域能力`() {
        val vpOnly =
            spec(
                """
            {"id":"g","name":"g","version":"1","protocol":"allbus.gtfs/1",
             "static":{"url":"https://a.org/static.zip"},
             "feeds":[{"url":"https://a.org/vp.pb","kind":"vehicle_positions"},
                      {"url":"https://a.org/tu.pb","kind":"trip_updates"}]}
                """.trimIndent(),
            )
        assertTrue(Capability.NOTICES !in vpOnly.derivedCaps)
        assertTrue(Capability.NOTICE_SCOPES !in vpOnly.derivedCaps)
    }

    @Test
    fun `trip_updates单独不新增能力`() {
        val s =
            spec(
                """
            {"id":"g","name":"g","version":"1","protocol":"allbus.gtfs/1",
             "static":{"url":"https://a.org/static.zip"},
             "feeds":[{"url":"https://a.org/tu.pb","kind":"trip_updates"}]}
                """.trimIndent(),
            )
        assertTrue(Capability.ROUTE_REALTIME !in s.derivedCaps)
        assertTrue(Capability.NOTICES !in s.derivedCaps)
        // TU 是到站质量增强:声明了 TU/VP feed 即具备 ARRIVAL_DETAILS(数据仍可能缺省)
        assertTrue(Capability.ARRIVAL_DETAILS in s.derivedCaps)
        // TripModifications 是 FeedEntity 级可选实体,RT feed 有能力携带
        assertTrue(Capability.TRIP_MODIFICATIONS in s.derivedCaps)
        assertTrue(Capability.TRIP_MODIFICATIONS !in spec(minimal).derivedCaps)
    }

    @Test
    fun `arrival_details随RT feed派生_纯静态不声明`() {
        val vp =
            spec(
                """
            {"id":"g","name":"g","version":"1","protocol":"allbus.gtfs/1",
             "static":{"url":"https://a.org/static.zip"},
             "feeds":[{"url":"https://a.org/vp.pb","kind":"vehicle_positions"}]}
                """.trimIndent(),
            )
        assertTrue(Capability.ARRIVAL_DETAILS in vp.derivedCaps)
        // 纯静态包没有实时可信度数据 → 不声明
        assertTrue(Capability.ARRIVAL_DETAILS !in spec(minimal).derivedCaps)
    }

    @Test
    fun `频率能力只能在摄入后派生_无频率不声明`() {
        assertEquals(emptySet<Capability>(), GtfsSpec.frequencyCapabilities(false))
        assertEquals(setOf(Capability.FREQUENCY_INFO), GtfsSpec.frequencyCapabilities(true))
    }

    @Test
    fun `票价能力只能在摄入后派生_文件存在与v1_v2区分`() {
        assertEquals(emptySet<Capability>(), GtfsSpec.fareCapabilities(null))
        assertEquals(
            setOf(Capability.FARE_INFO),
            GtfsSpec.fareCapabilities(
                io.allbus.core.gtfs.fare.FareTables(presentFiles = setOf("fare_attributes.txt")),
            ),
        )
        assertEquals(
            setOf(Capability.FARE_INFO, Capability.FARE_QUOTE),
            GtfsSpec.fareCapabilities(
                io.allbus.core.gtfs.fare.FareTables(
                    v1Attributes = listOf(
                        io.allbus.core.gtfs.fare.FareAttribute("F1", "2.00", 2.0, "CNY", 0, 0, null, null),
                    ),
                    presentFiles = setOf("fare_attributes.txt"),
                ),
            ),
        )
        assertEquals(
            setOf(Capability.FARE_INFO, Capability.FARE_QUOTE),
            GtfsSpec.fareCapabilities(
                io.allbus.core.gtfs.fare.FareTables(
                    products = listOf(
                        io.allbus.core.gtfs.fare.FareProductRow("P1", null, null, null, "2.00", 2.0, "CNY"),
                    ),
                    presentFiles = setOf("fare_products.txt", "fare_leg_rules.txt"),
                ),
            ),
        )
    }

    @Test
    fun `禁用字段出现_Parse报不生效`() {
        for (field in listOf(
            "\"capabilities\":[\"route_catalog\"]",
            "\"pollHintSeconds\":{\"notices\":10}",
            "\"minHostApi\":2",
        )) {
            val bad = minimal.dropLast(1) + ",$field}"
            val err = GtfsSpec.validate(manifest(bad)).errorOrNull()
            assertTrue("字段 $field 应被拒绝", err?.message?.contains("不生效") == true)
        }
        // net 无 entry → Parse;有 entry → 放行
        val netOnly = minimal.dropLast(1) + ",\"net\":[\"https://a.org/*\"]}"
        assertTrue(GtfsSpec.validate(manifest(netOnly)).errorOrNull()!!.message!!.contains("net"))
        val netWithEntry = minimal.dropLast(1) + ",\"net\":[\"https://login.a.org/*\"],\"entry\":\"auth.js\"}"
        assertEquals(null, GtfsSpec.validate(manifest(netWithEntry)).errorOrNull())
    }

    @Test
    fun `city块在gtfs族_Parse报不生效`() {
        // 一个 feed 就是一个城市(docs/multi-backend.md §6.2)。直接构造而非经解析器:
        // 解析器要求 city.param 指向本 manifest 的 settings 键,会先于工厂校验报错。
        val declaration = Json.parseToJsonElement(
            minimal.dropLast(1) + ",\"city\":{\"param\":\"cityId\"}}",
        ) as kotlinx.serialization.json.JsonObject
        val m = io.allbus.core.backend.BackendManifest(
            id = BackendId("io.allbus.gtfs.mini"),
            name = "Mini",
            version = "1.0.0",
            protocol = "allbus.gtfs/1",
            engine = EngineKind.NATIVE,
            capabilities = emptySet(),
            declaration = declaration,
        )
        val err = GtfsSpec.validate(m).errorOrNull()
        assertTrue(err?.message?.contains("不生效") == true)
    }

    @Test
    fun `scope声明_gtfs族放行_解析为作者显式覆盖`() {
        // 未声明时宿主从静态索引派生 bbox;作者显式声明则优先采纳(docs/multi-backend.md §6.3)
        val withScope = minimal.dropLast(1) +
            ",\"scope\":{\"city\":\"埃乌克\",\"bounds\":[22.30,53.78,22.42,53.86]}}"
        assertEquals(null, GtfsSpec.validate(manifest(withScope)).errorOrNull())
        val parsed = manifest(withScope)
        assertEquals("埃乌克", parsed.scope.city)
        assertEquals(22.30, parsed.scope.bounds!!.minLon, 1e-9)
        assertEquals(53.86, parsed.scope.bounds!!.maxLat, 1e-9)
    }

    @Test
    fun `static_url缺失或非法_Parse`() {
        assertTrue(
            GtfsSpec.validate(
                manifest(
                    """
            {"id":"g","name":"g","version":"1","protocol":"allbus.gtfs/1"}
                    """.trimIndent(),
                ),
            ).errorOrNull() != null,
        )
        assertTrue(
            GtfsSpec.validate(
                manifest(
                    """
            {"id":"g","name":"g","version":"1","protocol":"allbus.gtfs/1","static":{"url":"ftp://x/y.zip"}}
                    """.trimIndent(),
                ),
            ).errorOrNull() != null,
        )
    }

    @Test
    fun `auth逐URL覆盖_setting必须SECRET`() {
        val s =
            spec(
                """
            {"id":"g","name":"g","version":"1","protocol":"allbus.gtfs/1",
             "static":{"url":"https://a.org/static.zip","auth":{"in":"header","name":"x-api-key","setting":"mtaKey"}},
             "feeds":[{"url":"https://rt.obanyc.com/vp.pb"}],
             "auth":{"in":"query","name":"apikey","setting":"apiKey"},
             "settings":[{"key":"apiKey","kind":"SECRET"},{"key":"mtaKey","kind":"SECRET"}]}
                """.trimIndent(),
            )
        assertEquals(GtfsSpec.AuthSpec.Location.HEADER, s.staticAuth!!.location)
        assertEquals("mtaKey", s.staticAuth!!.settingKey)
        // feed 无显式 auth → 继承顶层 query 注入
        assertEquals(GtfsSpec.AuthSpec.Location.QUERY, s.feeds[0].auth!!.location)
        // 缺 required 语义:auth.setting 引用不存在的 SECRET → Parse
        val bad = minimal.dropLast(1) + ",\"auth\":{\"in\":\"query\",\"name\":\"k\",\"setting\":\"ghost\"}}"
        assertTrue(GtfsSpec.validate(manifest(bad)).errorOrNull() != null)
        // settings 非 SECRET → Parse
        val nonSecret = minimal.dropLast(1) + ",\"settings\":[{\"key\":\"e\",\"kind\":\"ENDPOINT\"}]}"
        assertTrue(GtfsSpec.validate(manifest(nonSecret)).errorOrNull()!!.message!!.contains("SECRET"))
    }

    @Test
    fun `attribution与include_routeTypes`() {
        val s =
            spec(
                """
            {"id":"g","name":"g","version":"1","protocol":"allbus.gtfs/1",
             "static":{"url":"https://a.org/static.zip"},
             "include":{"routeTypes":[3]},"attribution":"Data: MBTA"}
                """.trimIndent(),
            )
        assertEquals("Data: MBTA", s.attribution)
        assertEquals(setOf(3), s.includeRouteTypes)
    }
}
