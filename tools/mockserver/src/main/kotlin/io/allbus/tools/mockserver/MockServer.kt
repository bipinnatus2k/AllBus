package io.allbus.tools.mockserver

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 故障注入类型(docs/transit-api-v1.md §3)。 */
enum class Fault { NONE, LATENCY, ERROR, EMPTY, RATE_LIMIT }

/** 全局故障旋钮状态(/__control)。 */
class MockState {
    val fault = AtomicReference(Fault.NONE)

    /** 全局故障触发概率 0..1。 */
    @Volatile
    var rate: Double = 1.0
}

/** fixture 读取器:从 classpath(example-city/)加载,进程内缓存。 */
class FixtureStore(private val city: String = "example-city") {
    private val cache = HashMap<String, JsonObject>()

    fun load(path: String): JsonObject? = synchronized(cache) {
        cache.getOrPut(path) {
            val resource = "/$city/$path"
            val text = javaClass.getResourceAsStream(resource)?.bufferedReader(Charsets.UTF_8)?.readText()
                ?: return@synchronized null
            Json.parseToJsonElement(text) as JsonObject
        }
    }
}

/**
 * AllBus 参考后端 mock 服务器(合同基准:docs/transit-api-v1.md)。
 * 端点级 `?fault=latency|error|empty|ratelimit` 优先于全局旋钮;`/__control` 全局切换(带概率)。
 */
@Suppress("CyclomaticComplexMethod") // 测试服务器:端点与故障注入集中注册
fun Application.mockServerModule(state: MockState, fixtures: FixtureStore, latencyMs: Long = 3_000) {
    routing {
        get("/v1/routes") {
            if (applyFault(call, state, latencyMs)) return@get
            val query = call.request.queryParameters["query"]?.trim()?.takeIf { it.isNotEmpty() }
            val catalog = fixtures.load("route-catalog.json")
                ?: return@get call.respondJson(HttpStatusCode.InternalServerError, """{"error":"fixture missing"}""")
            val routes = catalog.jsonArray("routes").filter { r ->
                query == null ||
                    r.strOf("name")?.contains(query, ignoreCase = true) == true ||
                    r.strOf("longName")?.contains(query, ignoreCase = true) == true
            }
            call.respondJson(HttpStatusCode.OK, """{"routes":${routes.join()}}""")
        }

        get("/v1/routes/{id}") {
            if (applyFault(call, state, latencyMs)) return@get
            call.respondFixture(fixtures, "route-detail/${call.parameters["id"]}.json")
        }

        get("/v1/routes/{id}/realtime") {
            if (applyFault(call, state, latencyMs)) return@get
            val direction = call.request.queryParameters["direction"]
                ?: return@get call.respondJson(HttpStatusCode.BadRequest, """{"error":"direction required"}""")
            call.respondFixture(fixtures, "realtime/${call.parameters["id"]}@$direction.json")
        }

        get("/v1/stops/{id}/arrivals") {
            if (applyFault(call, state, latencyMs)) return@get
            val body = fixtures.load("arrivals/${call.parameters["id"]}.json") ?: run {
                return@get call.respondJson(HttpStatusCode.NotFound, """{"error":"no such stop"}""")
            }
            val routeId = call.request.queryParameters["routeId"]
            // 负数/非法 limit 视为不限,避免 take(-1) 抛异常变 500
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.takeIf { it >= 0 }
            val routes = body.jsonArray("routes")
                .filter { routeId == null || (it as? JsonObject)?.obj("route")?.strOf("id") == routeId }
                .map { r ->
                    if (limit == null) {
                        r
                    } else {
                        val obj = r as JsonObject
                        buildJsonObject {
                            obj.forEach { (k, v) -> if (k != "arrivals") put(k, v) }
                            put("arrivals", JsonArray(obj.jsonArray("arrivals").take(limit)))
                        }
                    }
                }
            call.respondJson(HttpStatusCode.OK, """{"stop":${body.obj("stop")},"routes":${routes.join()}}""")
        }

        get("/v1/stops") {
            if (applyFault(call, state, latencyMs)) return@get
            val query = call.request.queryParameters["query"]?.trim()?.takeIf { it.isNotEmpty() }
            val index = fixtures.load("stops-index.json")
                ?: return@get call.respondJson(HttpStatusCode.InternalServerError, """{"error":"fixture missing"}""")
            val stops = index.jsonArray("stops").filter { s ->
                query == null || s.strOf("name")?.contains(query, ignoreCase = true) == true
            }
            call.respondJson(HttpStatusCode.OK, """{"stops":${stops.join()}}""")
        }

        get("/v1/notices") {
            if (applyFault(call, state, latencyMs)) return@get
            val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 0
            val body = fixtures.load("notices/page-$page.json")
            if (body == null) {
                call.respondJson(HttpStatusCode.OK, """{"items":[],"hasMore":false}""")
            } else {
                call.respondJson(HttpStatusCode.OK, body.toString())
            }
        }

        get("/__control") {
            call.respondJson(
                HttpStatusCode.OK,
                """{"fault":"${state.fault.get().name.lowercase()}","rate":${state.rate}}""",
            )
        }

        post("/__control") {
            val parsed = runCatching { Json.parseToJsonElement(call.receiveText()) as JsonObject }.getOrNull()
            parsed?.strOf("fault")?.uppercase()?.let { f ->
                runCatching { Fault.valueOf(f) }.getOrNull()?.let { state.fault.set(it) }
            }
            parsed?.strOf("rate")?.toDoubleOrNull()
                ?.takeUnless { it.isNaN() }
                ?.let { state.rate = it.coerceIn(0.0, 1.0) }
            call.respondJson(
                HttpStatusCode.OK,
                """{"fault":"${state.fault.get().name.lowercase()}","rate":${state.rate}}""",
            )
        }
    }
}

// ── helpers ──────────────────────────────────────────────────────────────────

private fun List<JsonElement>.join(): String = joinToString(",", "[", "]") { it.toString() }

private suspend fun applyFault(call: ApplicationCall, state: MockState, latencyMs: Long): Boolean {
    val param = call.request.queryParameters["fault"]?.let { f ->
        runCatching { Fault.valueOf(f.uppercase()) }.getOrNull()
    }
    val global = state.fault.get().takeIf { it != Fault.NONE }
    val fault = param ?: if (global != null && Math.random() < state.rate) global else Fault.NONE
    return when (fault) {
        Fault.LATENCY -> {
            delay(latencyMs)
            false
        }
        Fault.ERROR -> {
            call.respondJson(HttpStatusCode.InternalServerError, """{"error":"injected fault"}""")
            true
        }
        Fault.EMPTY -> {
            call.respondJson(HttpStatusCode.Gone, """{"error":"no service"}""")
            true
        }
        Fault.RATE_LIMIT -> {
            call.response.header("Retry-After", "30")
            call.respondJson(HttpStatusCode.TooManyRequests, """{"error":"rate limited"}""")
            true
        }
        else -> false
    }
}

private suspend fun ApplicationCall.respondFixture(fixtures: FixtureStore, path: String) {
    val body = fixtures.load(path)
    if (body == null) {
        respondJson(HttpStatusCode.NotFound, """{"error":"no such resource: $path"}""")
    } else {
        respondJson(HttpStatusCode.OK, body.toString())
    }
}

private suspend fun ApplicationCall.respondJson(status: HttpStatusCode, text: String) {
    respondText(text, ContentType.Application.Json, status)
}

private fun JsonElement.strOf(key: String): String? = (this as? JsonObject)?.let { obj ->
    (obj[key] as? JsonPrimitive)?.content
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.jsonArray(key: String): List<JsonElement> =
    (this[key] as? JsonArray)?.toList() ?: emptyList()
