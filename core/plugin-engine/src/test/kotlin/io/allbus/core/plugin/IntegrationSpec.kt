package io.allbus.core.plugin

import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.ProtocolCodec
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.plugin.PluginLoader
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 集成测试:reference JS 插件(经引擎+沙箱宿主+codec)与「fixtures 直连 codec」结果一致。
 * host.http 由 MockEngine 供给 fixtures 内容——证明插件全链路(注册→派发→http桥→信封→codec→领域)。
 */
class IntegrationSpec {

    private val json = Json { ignoreUnknownKeys = true }

    /** fixture 读取(classpath /example-city/<path>),供 MockEngine 按路由返回。 */
    private fun fixture(path: String): String? =
        IntegrationSpec::class.java.getResourceAsStream("/example-city/$path")?.bufferedReader(Charsets.UTF_8)?.readText()

    /** 按 name 子串过滤 {routes|stops:[...]}(与真实 mockserver 行为一致)。 */
    private fun filterNamed(body: String?, key: String, query: String?): String? {
        if (body == null || query.isNullOrBlank()) return body
        val obj = json.parseToJsonElement(body) as JsonObject
        val arr = (obj[key] as? kotlinx.serialization.json.JsonArray) ?: return body
        val filtered = arr.filter { el ->
            ((el as? JsonObject)?.get("name")?.let { (it as kotlinx.serialization.json.JsonPrimitive).content } ?: "")
                .contains(query, ignoreCase = true)
        }
        return """{"$key":${filtered.joinToString(",", "[", "]") { "$it" }}}"""
    }

    private fun mockServerClient(): HttpClient = HttpClient(
        MockEngine { request ->
            val url = request.url.toString().substringBefore("?")
            val query = request.url.parameters
            val body: String? = when {
                url.endsWith("/v1/routes") -> filterNamed(fixture("route-catalog.json"), "routes", query["query"])
                url.matches(Regex(".*/v1/routes/[^/]+/realtime")) ->
                    fixture("realtime/${url.substringAfterLast("/routes/").substringBefore("/realtime")}@${query["direction"]}.json")
                url.matches(Regex(".*/v1/routes/[^/]+")) -> fixture("route-detail/${url.substringAfterLast("/routes/")}.json")
                url.matches(
                    Regex(".*/v1/stops/[^/]+/arrivals"),
                ) -> fixture("arrivals/${url.substringAfterLast("/stops/").substringBefore("/arrivals")}.json")
                url.endsWith("/v1/stops") -> filterNamed(fixture("stops-index.json"), "stops", query["query"])
                url.contains("/v1/notices") -> fixture("notices/page-${query["page"] ?: 0}.json")
                else -> null
            }
            if (body == null) {
                respond("""{"error":"no fixture for $url"}""", HttpStatusCode.NotFound, headersOf("Content-Type", "application/json"))
            } else {
                respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
            }
        },
    )

    private suspend fun referenceClient(): Pair<io.allbus.core.backend.TransitBackend, ProtocolCodec> {
        val loader = PluginLoader(
            engine = QuickJsEngine(classpathPluginReader()),
            contentReader = classpathPluginReader(),
            httpClient = mockServerClient(),
        )
        val install = loader.loadAsset("reference").getOrNull()!!
        return install.backend to ProtocolCodec()
    }

    private fun fixtureEnvelope(path: String): JsonObject {
        val data = json.parseToJsonElement(fixture(path)!!) as JsonObject
        return json.parseToJsonElement(
            """{"v":${Negotiation.HOST_PROTOCOL_MAJOR},"ok":true,"data":$data}""",
        ) as JsonObject
    }

    @Test
    fun `catalog_插件路径与直连codec一致`() = runTest {
        val (backend, codec) = referenceClient()
        val viaPlugin = backend.routeCatalog(null).getOrNull()!!
        val viaDirect = codec.routeCatalog(fixtureEnvelope("route-catalog.json"), "direct").getOrNull()!!
        assertEquals(viaDirect, viaPlugin)
    }

    @Test
    fun `detail_双方向_一致`() = runTest {
        val (backend, codec) = referenceClient()
        val viaPlugin = backend.routeDetail(RouteId("r-101")).getOrNull()!!
        val viaDirect = codec.routeDetail(fixtureEnvelope("route-detail/r-101.json"), "direct").getOrNull()!!
        assertEquals(viaDirect, viaPlugin)
        assertEquals(2, viaPlugin.directions.size)
    }

    @Test
    fun `realtime_一致`() = runTest {
        val (backend, codec) = referenceClient()
        val viaPlugin = backend.routeRealtime(RouteId("r-101"), io.allbus.core.model.DirectionId("r-101.outbound")).getOrNull()!!
        val viaDirect = codec.routeRealtime(
            fixtureEnvelope("realtime/r-101@r-101.outbound.json"),
            "direct",
        ).getOrNull()!!
        assertEquals(viaDirect, viaPlugin)
    }

    @Test
    fun `arrivals_一致`() = runTest {
        val (backend, codec) = referenceClient()
        val viaPlugin = backend.stopArrivals(StopId("s-001")).getOrNull()!!
        val viaDirect = codec.stopArrivals(fixtureEnvelope("arrivals/s-001.json"), "direct").getOrNull()!!
        assertEquals(viaDirect, viaPlugin)
        assertEquals(3, viaPlugin.routes.size)
    }

    @Test
    fun `notices_一致`() = runTest {
        val (backend, codec) = referenceClient()
        val viaPlugin = backend.notices(0, 20).getOrNull()!!
        val viaDirect = codec.notices(fixtureEnvelope("notices/page-0.json"), "direct", cursor = 0).getOrNull()!!
        assertEquals(viaDirect, viaPlugin)
        assertEquals(3, viaPlugin.items.size)
        assertEquals(1, viaPlugin.nextCursor)
    }

    @Test
    fun `stopSearch_一致`() = runTest {
        val (backend, codec) = referenceClient()
        val viaPlugin = backend.stopSearch("人民").getOrNull()!!
        val direct = json.parseToJsonElement(
            """{"stops":[
                {"id":"s-002","name":"人民政府","lat":31.2290,"lon":121.4742},
                {"id":"s-004","name":"人民广场","lat":31.2298,"lon":121.4749}]}""",
        ) as JsonObject
        val viaDirect = codec.stopSearch(
            json.parseToJsonElement("""{"v":1,"ok":true,"data":$direct}""") as JsonObject,
            "direct",
        ).getOrNull()!!
        assertEquals(viaDirect, viaPlugin)
        assertTrue(viaPlugin.isNotEmpty())
    }
}
