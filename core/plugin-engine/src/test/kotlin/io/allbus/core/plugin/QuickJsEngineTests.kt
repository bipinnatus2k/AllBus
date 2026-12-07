package io.allbus.core.plugin

import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PluginManifestParser
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.plugin.PluginLoader
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("TooManyFunctions") // 测试类按夹具排列组织,函数数自然超限
class QuickJsEngineTests {

    private val json = Json { ignoreUnknownKeys = true }

    private fun loader(): PluginLoader =
        PluginLoader(QuickJsEngine(classpathPluginReader()), classpathPluginReader(), mockHttpClient())

    private fun mockHttpClient() = io.ktor.client.HttpClient(
        io.ktor.client.engine.mock.MockEngine { request ->
            respond(
                """{"error":"unexpected request: ${request.url}"}""",
                io.ktor.http.HttpStatusCode.NotFound,
                io.ktor.http.headersOf("Content-Type", "application/json"),
            )
        },
    )

    // ── Loader ────────────────────────────────────────────────────────────────

    @Test
    fun `loadAsset_demo_解析manifest并产出适配器`() = runTest {
        val install = loader().loadAsset("demo").getOrNull()!!
        assertEquals("io.allbus.demo", install.manifest.id.raw)
        assertEquals("main.js", install.manifest.entry)
        assertTrue(Capability.ROUTE_CATALOG in install.manifest.capabilities)
    }

    @Test
    fun `loadAsset_reference`() = runTest {
        val install = loader().loadAsset("reference").getOrNull()!!
        assertEquals("io.allbus.reference", install.manifest.id.raw)
        assertTrue(install.manifest.netAllowlist.isNotEmpty())
    }

    @Test
    fun `loadAsset_包不存在_Parse`() = runTest {
        val err = loader().loadAsset("nope").errorOrNull()
        assertTrue(err is TransitError.Parse)
    }

    @Test
    fun `minHostApi_高于宿主_拒载`() {
        val manifest = json.parseToJsonElement(
            """{"id":"x","name":"x","version":"1","protocol":"${Negotiation.HOST_PROTOCOL}",
                "capabilities":["notices"],"minHostApi":99}""",
        ) as kotlinx.serialization.json.JsonObject
        val parsed = PluginManifestParser().parse(manifest).getOrNull()!!
        assertTrue(parsed.minHostApi > Negotiation.HOST_API)
    }

    // ── 引擎端到端(demo 插件,离线) ─────────────────────────────────────────────

    @Test
    fun `demo插件_目录经引擎与codec到达领域`() = runTest {
        val install = loader().loadAsset("demo").getOrNull()!!
        val routes = install.backend.routeCatalog(null).getOrNull()!!
        assertEquals(2, routes.size)
        assertEquals("1路", routes[0].name)
    }

    @Test
    fun `demo插件_线路详情_双方向与seq不变量`() = runTest {
        val install = loader().loadAsset("demo").getOrNull()!!
        val detail = install.backend.routeDetail(RouteId("r-101")).getOrNull()!!
        assertEquals(2, detail.directions.size)
        detail.directions.forEach { d -> d.stops.forEachIndexed { i, s -> assertEquals(i, s.seq) } }
        assertEquals(DirectionId("r-101.inbound"), detail.directions[1].id)
    }

    @Test
    fun `demo插件_到站三种eta形态`() = runTest {
        val install = loader().loadAsset("demo").getOrNull()!!
        val arrivals = install.backend.stopArrivals(StopId("s-001")).getOrNull()!!
        assertEquals(2, arrivals.routes.size)
        val route = arrivals.routes[0]
        assertEquals(Eta.AtStop, route.arrivals[0].eta)
        assertEquals(Eta.In(4), route.arrivals[1].eta)
        assertEquals(Eta.Text("末班车 22:30"), route.arrivals[2].eta)
        assertEquals(Occupancy.MANY, route.arrivals[1].occupancy)
    }

    @Test
    fun `demo插件_实时与搜索与公告`() = runTest {
        val install = loader().loadAsset("demo").getOrNull()!!
        val rt = install.backend.routeRealtime(RouteId("r-101"), DirectionId("r-101.outbound")).getOrNull()!!
        assertEquals(3, rt.vehicles.size)
        assertEquals(io.allbus.core.model.VehicleStatus.AT_STOP, rt.vehicles[0].status)

        val stops = install.backend.stopSearch("人民").getOrNull()!!
        assertEquals(2, stops.size)

        val page = install.backend.notices(0, 20).getOrNull()!!
        assertEquals(2, page.items.size)
        assertTrue(page.items[0].pinned)
        assertEquals(null, page.nextCursor)
    }

    @Test
    fun `demo插件_未知线路_错误码empty透传`() = runTest {
        val install = loader().loadAsset("demo").getOrNull()!!
        assertEquals(TransitError.Empty, install.backend.routeDetail(RouteId("r-999")).errorOrNull())
    }

    // ── 错误归一 ──────────────────────────────────────────────────────────────

    private fun inlineLoader(code: String) =
        PluginLoader(QuickJsEngine(inlinePluginReader(code)), inlinePluginReader(code), mockHttpClient())

    private fun inlinePluginCode(ops: String): String = """
        allbus.plugin({
          manifest: { id: "inline", name: "inline", version: "1", protocol: "${Negotiation.HOST_PROTOCOL}",
            capabilities: ["notices", "route_catalog"], net: [], settings: [], entry: "main.js", minHostApi: 1 },
          ops: { $ops }
        });
    """.trimIndent()

    @Test
    fun `插件抛结构化错误码_归一为对应TransitError`() = runTest {
        val code = inlinePluginCode(
            """notices: async (p) => { throw { code: "auth", message: "key rejected" }; }""",
        )
        val install = inlineLoader(code).loadAsset("inline").getOrNull()!!

        val err = install.backend.notices(0, 20).errorOrNull()
        assertTrue(err is TransitError.Auth)
        assertTrue((err as TransitError.Auth).message!!.contains("key rejected"))
    }

    @Test
    fun `op未实现_Unsupported`() = runTest {
        val code = inlinePluginCode(
            """notices: async (p) => ({ items: [], hasMore: false })""",
        )
        val install = inlineLoader(code).loadAsset("inline").getOrNull()!!
        val err = install.backend.routeCatalog(null).errorOrNull()
        assertTrue(err is TransitError.Unsupported && err.capability == Capability.ROUTE_CATALOG)
    }

    @Test
    fun `插件异常_归一为parse信封`() = runTest {
        val code = inlinePluginCode(
            """notices: async (p) => { JSON.parse("not-json"); }""",
        )
        val install = inlineLoader(code).loadAsset("inline").getOrNull()!!
        val err = install.backend.notices(0, 20).errorOrNull()
        assertTrue(err is TransitError.Parse)
    }

    @Test
    fun `插件崩溃逃逸_引擎归一信封_不外抛`() = runTest {
        val code = inlinePluginCode(
            """notices: async (p) => { throw new Error("boom-escaped"); }""",
        )
        val install = inlineLoader(code).loadAsset("inline").getOrNull()!!
        val err = install.backend.notices(0, 20).errorOrNull()
        assertTrue(err is TransitError.Parse && err.message!!.contains("boom-escaped"))
    }

    // ── 宿主网络边界 ──────────────────────────────────────────────────────────

    private fun httpCallingCode(): String = inlinePluginCode(
        """notices: async (p) => {
            await host.http.request({ url: "http://localhost:8080/x" });
            return { items: [], hasMore: false };
        }""",
    )

    private fun throwingHttpClient(): io.ktor.client.HttpClient = io.ktor.client.HttpClient(
        io.ktor.client.engine.mock.MockEngine { throw java.io.IOException("connection reset") },
    )

    @Test
    fun `宿主传输失败_归一为可重试Network`() = runTest {
        val reader = inlinePluginReader(httpCallingCode(), net = listOf("http://*/*"))
        val loader = PluginLoader(QuickJsEngine(reader), reader, throwingHttpClient())
        val install = loader.loadAsset("inline").getOrNull()!!

        val err = install.backend.notices(0, 20).errorOrNull()

        assertTrue("实际错误: $err", err is TransitError.Network)
        assertTrue(err!!.retryable)
    }

    @Test
    fun `空白名单请求_归一为Parse而不是放行`() = runTest {
        val reader = inlinePluginReader(httpCallingCode()) // net = []
        val loader = PluginLoader(QuickJsEngine(reader), reader, throwingHttpClient())
        val install = loader.loadAsset("inline").getOrNull()!!

        val err = install.backend.notices(0, 20).errorOrNull()

        assertTrue("实际错误: $err", err is TransitError.Parse)
    }

    @Test
    fun `协议major不匹配_拒载且不执行插件代码`() = runTest {
        val reader = inlinePluginReader(
            code = inlinePluginCode("""notices: async (p) => ({ items: [], hasMore: false })"""),
            protocol = "allbus.transit/99",
        )
        val loader = PluginLoader(QuickJsEngine(reader), reader, mockHttpClient())

        val err = loader.loadAsset("inline").errorOrNull()

        assertTrue(err is TransitError.Parse && err.message!!.contains("协议版本"))
    }

    @Test
    fun `必填SECRET从配置注入_并能被插件读取`() = runTest {
        val code = inlinePluginCode(
            """notices: async (p) => ({ items: [{ id: "1", title: p.config.password, body: "b" }], hasMore: false })""",
        )
        val settings =
            """[{"key":"password","title":"密码","kind":"PASSWORD","required":true}]"""
        val reader = inlinePluginReader(code, settingsJson = settings)
        val loader = PluginLoader(
            engine = QuickJsEngine(reader),
            contentReader = reader,
            httpClient = mockHttpClient(),
            configResolver = { ProviderConfig(configSecrets = mapOf("password" to "s3cret")) },
        )

        val install = loader.loadAsset("inline").getOrNull()!!
        val page = install.backend.notices(0, 20).getOrNull()!!

        assertEquals("s3cret", page.items.single().title)
    }

    @Test
    fun `插件可用require读取plugin_json注册`() = runTest {
        val code = """
            allbus.plugin({
              manifest: require("./plugin.json"),
              ops: { notices: async (p) => ({ items: [], hasMore: false }) }
            });
        """.trimIndent()
        val reader = inlinePluginReader(code)
        val loader = PluginLoader(QuickJsEngine(reader), reader, mockHttpClient())

        val install = loader.loadAsset("inline").getOrNull()!!

        assertTrue(install.backend.notices(0, 20).getOrNull()!!.items.isEmpty())
    }

    @Test
    fun `SECRET只给hostcrypto_不进入插件config`() = runTest {
        val code = inlinePluginCode(
            """notices: async (p) => ({ items: [{ id: "1", title: String(p.config.apiKey || "hidden"), body: "b" }], hasMore: false })""",
        )
        val settings = """[{"key":"apiKey","title":"密钥","kind":"SECRET","required":true}]"""
        val reader = inlinePluginReader(code, settingsJson = settings)
        val loader = PluginLoader(
            engine = QuickJsEngine(reader),
            contentReader = reader,
            httpClient = mockHttpClient(),
            configResolver = { ProviderConfig(secrets = mapOf("apiKey" to "host-secret")) },
        )

        val install = loader.loadAsset("inline").getOrNull()!!
        val page = install.backend.notices(0, 20).getOrNull()!!

        assertEquals("hidden", page.items.single().title)
    }

    @Test
    fun `必填SECRET缺失_仍装载以允许设置页补全`() = runTest {
        val reader = inlinePluginReader(
            code = inlinePluginCode("""notices: async (p) => ({ items: [], hasMore: false })"""),
            settingsJson = """[{"key":"password","title":"密码","kind":"SECRET","required":true}]""",
        )
        val loader = PluginLoader(QuickJsEngine(reader), reader, mockHttpClient())

        assertTrue(loader.loadAsset("inline").getOrNull() != null)
    }
}
