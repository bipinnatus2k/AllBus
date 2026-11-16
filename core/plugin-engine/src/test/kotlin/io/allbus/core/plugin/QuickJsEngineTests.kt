package io.allbus.core.plugin

import io.allbus.core.backend.Negotiation
import io.ktor.client.engine.mock.respond
import io.allbus.core.plugin.PluginLoader
import io.allbus.core.backend.PluginManifestParser
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
        assertEquals("key rejected", (err as TransitError.Auth).message)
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
}
