package io.allbus.tools.mockserver

import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.ProtocolCodec
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MockServerSpec {

    private val json = Json { ignoreUnknownKeys = true }

    private fun serve(
        state: MockState = MockState(),
        block: suspend (HttpClient) -> Unit,
    ) = testApplication {
        application { mockServerModule(state, FixtureStore(), latencyMs = 1) }
        block(client)
    }

    private suspend fun HttpClient.getJson(url: String): Pair<HttpStatusCode, JsonObject> {
        val resp = get(url)
        val body = json.parseToJsonElement(resp.bodyAsText()) as JsonObject
        return resp.status to body
    }

    private fun envelope(data: JsonObject): JsonObject = buildJsonObject {
        put("v", Negotiation.HOST_PROTOCOL_MAJOR)
        put("ok", true)
        put("data", data)
    }

    // ── 端点 ─────────────────────────────────────────────────────────────────

    @Test
    fun `routes_全量四条_query过滤`() = serve { client ->
        val (status, all) = client.getJson("/v1/routes")
        assertEquals(HttpStatusCode.OK, status)
        assertEquals(4, all.arr("routes").size)

        val (_, filtered) = client.getJson("/v1/routes?query=1路")
        assertEquals(1, filtered.arr("routes").size)
        assertEquals("1路", filtered.arr("routes")[0].jsonObject.strOf("name"))
    }

    @Test
    fun `routeDetail_双方向_未知线路404`() = serve { client ->
        val (status, detail) = client.getJson("/v1/routes/r-101")
        assertEquals(HttpStatusCode.OK, status)
        assertEquals(2, detail.arr("directions").size)

        assertEquals(HttpStatusCode.NotFound, client.getJson("/v1/routes/r-999").first)
    }

    @Test
    fun `realtime_按方向取数_缺direction400`() = serve { client ->
        val (status, rt) = client.getJson("/v1/routes/r-101/realtime?direction=r-101.outbound")
        assertEquals(HttpStatusCode.OK, status)
        assertEquals(4, rt.arr("vehicles").size)

        assertEquals(HttpStatusCode.BadRequest, client.getJson("/v1/routes/r-101/realtime").first)
        assertEquals(HttpStatusCode.NotFound, client.getJson("/v1/routes/r-101/realtime?direction=d-nope").first)
    }

    @Test
    fun `arrivals_routeId过滤_limit截断_未知站点404`() = serve { client ->
        val (status, all) = client.getJson("/v1/stops/s-001/arrivals")
        assertEquals(HttpStatusCode.OK, status)
        assertEquals(3, all.arr("routes").size)

        val (_, only101) = client.getJson("/v1/stops/s-001/arrivals?routeId=r-101")
        assertEquals(1, only101.arr("routes").size)

        val (_, limited) = client.getJson("/v1/stops/s-001/arrivals?limit=2")
        assertEquals(2, limited.arr("routes")[0].jsonObject.arr("arrivals").size)
        // 负数 limit 视为不限,不能把 take(-1) 抛成 500
        assertEquals(HttpStatusCode.OK, client.getJson("/v1/stops/s-001/arrivals?limit=-1").first)

        assertEquals(HttpStatusCode.NotFound, client.getJson("/v1/stops/s-999/arrivals").first)
    }

    @Test
    fun `stops_query过滤`() = serve { client ->
        val (_, all) = client.getJson("/v1/stops")
        assertEquals(10, all.arr("stops").size)
        val (_, filtered) = client.getJson("/v1/stops?query=人民政府")
        assertEquals(1, filtered.arr("stops").size)
        assertEquals("s-002", filtered.arr("stops")[0].jsonObject.strOf("id"))
    }

    @Test
    fun `notices_分页_越界为空`() = serve { client ->
        val (_, p0) = client.getJson("/v1/notices?page=0")
        assertEquals(3, p0.arr("items").size)
        assertEquals(true, p0.strOf("hasMore")?.toBooleanStrict())

        val (_, p1) = client.getJson("/v1/notices?page=1")
        assertEquals(1, p1.arr("items").size)

        val (_, beyond) = client.getJson("/v1/notices?page=9")
        assertEquals(0, beyond.arr("items").size)
    }

    // ── 故障注入 ──────────────────────────────────────────────────────────────

    @Test
    fun `端点级故障_error与empty与ratelimit`() = serve { client ->
        assertEquals(HttpStatusCode.InternalServerError, client.getJson("/v1/routes?fault=error").first)
        assertEquals(HttpStatusCode.Gone, client.getJson("/v1/routes?fault=empty").first)
        val (status, _) = client.getJson("/v1/routes?fault=rate_limit")
        assertEquals(HttpStatusCode.TooManyRequests, status)
        assertEquals(HttpStatusCode.OK, client.getJson("/v1/routes").first) // 参数级故障不影响其他请求
    }

    @Test
    fun `全局旋钮_切换与复位`() = serve { client ->
        client.post("/__control") {
            header(HttpHeaders.ContentType, "application/json")
            setBody("""{"fault":"error","rate":1.0}""")
        }
        assertEquals(HttpStatusCode.InternalServerError, client.getJson("/v1/routes").first)
        client.post("/__control") {
            header(HttpHeaders.ContentType, "application/json")
            setBody("""{"fault":"none"}""")
        }
        assertEquals(HttpStatusCode.OK, client.getJson("/v1/routes").first)
    }

    // ── 合同测试:服务器实际输出 → ProtocolCodec → 领域 ─────────────────────────

    private val codec = ProtocolCodec()

    private suspend fun HttpClient.enveloped(url: String): JsonObject {
        val (_, body) = getJson(url)
        return envelope(body)
    }

    @Test
    fun `合同_catalog经codec得四条领域线路`() = serve { client ->
        val routes = codec.routeCatalog(client.enveloped("/v1/routes"), "mockserver").getOrNull()!!
        assertEquals(4, routes.size)
        assertEquals("r-101", routes[0].id.raw)
    }

    @Test
    fun `合同_detail经codec方向不变量成立`() = serve { client ->
        val detail = codec.routeDetail(client.enveloped("/v1/routes/r-101"), "mockserver").getOrNull()!!
        assertEquals(2, detail.directions.size)
        detail.directions.forEach { d ->
            d.stops.forEachIndexed { i, s -> assertEquals(i, s.seq) }
        }
    }

    @Test
    fun `合同_realtime与arrivals与notices经codec解码`() = serve { client ->
        val rt = codec.routeRealtime(
            client.enveloped("/v1/routes/r-101/realtime?direction=r-101.outbound"),
            "mockserver",
        ).getOrNull()!!
        assertEquals(4, rt.vehicles.size)

        val arrivals = codec.stopArrivals(client.enveloped("/v1/stops/s-001/arrivals"), "mockserver").getOrNull()!!
        assertEquals(3, arrivals.routes.size)
        assertEquals("火车站", arrivals.stop.name)

        val page = codec.notices(client.enveloped("/v1/notices?page=0"), "mockserver", cursor = 0).getOrNull()!!
        assertEquals(3, page.items.size)
        assertEquals(1, page.nextCursor)
    }

    @Test
    fun `合同_stopsSearch经codec`() = serve { client ->
        val stops = codec.stopSearch(client.enveloped("/v1/stops?query=人民"), "mockserver").getOrNull()!!
        assertEquals(2, stops.size) // 人民政府 + 人民广场
    }

    // ── 工具 ─────────────────────────────────────────────────────────────────

    private fun JsonObject.arr(key: String): List<JsonElement> = (this[key] as? JsonArray)?.toList() ?: emptyList()

    private fun JsonObject.strOf(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.content

    private fun JsonElement.strOf(): String? = (this as? kotlinx.serialization.json.JsonPrimitive)?.content
}
