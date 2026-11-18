package io.allbus.core.plugin

import io.allbus.core.backend.HostHttpRequest
import io.allbus.core.backend.HostLogLevel
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxHostFunctionsSpec {

    private fun client(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) = HttpClient(MockEngine(handler))

    private val okHandler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = {
        respond("""{"ok":true}""", HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
    }

    @Test
    fun `glob匹配_星号跨段`() {
        assertTrue(globMatches("http://localhost:8080/*", "http://localhost:8080/v1/routes"))
        assertTrue(globMatches("http://localhost:8080/*", "http://localhost:8080/"))
        assertTrue(!globMatches("http://localhost:8080/*", "http://evil.example.com/v1"))
    }

    @Test
    fun `httpRequest_白名单内_返回status与headers`() = runBlocking {
        val host = SandboxHostFunctions(
            backendId = "t",
            httpClient = client(okHandler),
            netAllowlist = listOf("http://localhost:8080/*"),
        )
        val resp = host.httpRequest(HostHttpRequest(url = "http://localhost:8080/v1/routes"))
        assertEquals(200, resp.status)
        assertEquals("application/json", resp.headers["content-type"]) // header 名小写
    }

    @Test
    fun `httpRequest_白名单违规_抛ALLOWLIST不发起请求`() = runBlocking {
        var networkTouched = false
        val host = SandboxHostFunctions(
            backendId = "t",
            httpClient = client {
                networkTouched = true
                respond("", HttpStatusCode.OK)
            },
            netAllowlist = listOf("http://localhost:8080/*"),
        )
        val e = runCatching {
            host.httpRequest(HostHttpRequest(url = "http://evil.example.com/v1"))
        }.exceptionOrNull()
        assertTrue(e is PluginHostException && e.kind == HostRejectKind.ALLOWLIST)
        assertTrue(!networkTouched)
    }

    @Test
    fun `空白名单_默认拒绝且不发起请求`() = runBlocking {
        var networkTouched = false
        val host = SandboxHostFunctions(
            backendId = "t",
            httpClient = client {
                networkTouched = true
                respond("", HttpStatusCode.OK)
            },
        )
        val e = runCatching {
            host.httpRequest(HostHttpRequest(url = "http://localhost:8080/v1"))
        }.exceptionOrNull()
        assertTrue(e is PluginHostException && e.kind == HostRejectKind.ALLOWLIST)
        assertTrue(e!!.message!!.startsWith("PLUGIN_ERROR:allowlist:"))
        assertTrue(!networkTouched)
    }

    @Test
    fun `3xx返回给插件处理_不自动跟随`() = runBlocking {
        var requests = 0
        val host = SandboxHostFunctions(
            backendId = "t",
            httpClient = HttpClient(
                MockEngine {
                    requests++
                    respond("", HttpStatusCode.Found, headersOf("Location", "http://evil.example.com/"))
                },
            ) { followRedirects = false },
            netAllowlist = listOf("http://localhost:8080/*"),
        )
        val resp = host.httpRequest(HostHttpRequest(url = "http://localhost:8080/redirect"))
        assertEquals(302, resp.status)
        assertEquals(1, requests)
    }

    @Test
    fun `传输失败异常携带协议network前缀`() = runBlocking {
        val host = SandboxHostFunctions(
            backendId = "t",
            httpClient = client { throw IllegalStateException("connection reset") },
            netAllowlist = listOf("http://*/*"),
        )
        val e = runCatching {
            host.httpRequest(HostHttpRequest(url = "http://localhost:8080/x"))
        }.exceptionOrNull()
        assertTrue(e is PluginHostException && e.kind == HostRejectKind.NETWORK)
        assertTrue(e!!.message!!.startsWith("PLUGIN_ERROR:network:"))
    }

    @Test
    fun `4xx与5xx不抛_仅传输失败抛NETWORK`() = runBlocking {
        val host = SandboxHostFunctions(
            backendId = "t",
            httpClient = client { request ->
                when {
                    request.url.pathSegments.last() == "404" -> respond("nope", HttpStatusCode.NotFound)
                    request.url.pathSegments.last() == "500" -> respond("boom", HttpStatusCode.InternalServerError)
                    else -> throw IllegalStateException("connection reset")
                }
            },
            netAllowlist = listOf("http://*/*"),
        )
        assertEquals(404, host.httpRequest(HostHttpRequest(url = "http://x/404")).status)
        assertEquals(500, host.httpRequest(HostHttpRequest(url = "http://x/500")).status)
        val e = runCatching { host.httpRequest(HostHttpRequest(url = "http://x/reset")) }.exceptionOrNull()
        assertTrue(e is PluginHostException && e.kind == HostRejectKind.NETWORK)
    }

    @Test
    fun `超时_抛TIMEOUT`() = runBlocking {
        val host = SandboxHostFunctions(
            backendId = "t",
            httpClient = client { request ->
                kotlinx.coroutines.delay(1_000)
                respond("", HttpStatusCode.OK)
            },
            defaultTimeoutMs = 50,
            netAllowlist = listOf("http://*/*"),
        )
        val e = runCatching { host.httpRequest(HostHttpRequest(url = "http://slow/")) }.exceptionOrNull()
        assertTrue(e is PluginHostException && e.kind == HostRejectKind.TIMEOUT)
    }

    @Test
    fun `hmac按名解析密钥_未知密钥名拒绝`() = runBlocking {
        val host = SandboxHostFunctions(
            backendId = "t",
            httpClient = client(okHandler),
            secrets = mapOf("appKey" to "secret123"),
        )
        // 已知向量:HMAC-SHA256("secret123", "data")
        val expected = javax.crypto.Mac.getInstance("HmacSHA256").run {
            init(javax.crypto.spec.SecretKeySpec("secret123".toByteArray(), "HmacSHA256"))
            doFinal("data".toByteArray()).joinToString("") { "%02x".format(it) }
        }
        assertEquals(expected, host.hmacSha256("appKey", "data".toByteArray()).joinToString("") { "%02x".format(it) })
        val e = runCatching { host.hmacSha256("nope", "data".toByteArray()) }.exceptionOrNull()
        assertTrue(e is PluginHostException)
    }

    @Test
    fun `log自动加插件前缀`() {
        val seen = mutableListOf<Pair<HostLogLevel, String>>()
        val host = SandboxHostFunctions(backendId = "t", httpClient = client(okHandler), logSink = { l, m -> seen.add(l to m) })
        host.log(HostLogLevel.WARN, "careful")
        assertEquals(HostLogLevel.WARN to "[t] careful", seen.single())
    }

    @Test
    fun `forManifest_白名单来自manifest`() {
        val manifest = io.allbus.core.backend.BackendManifest(
            id = io.allbus.core.backend.BackendId("m"),
            name = "m",
            version = "1.0.0",
            protocol = io.allbus.core.backend.Negotiation.HOST_PROTOCOL,
            engine = io.allbus.core.backend.EngineKind.QUICKJS,
            capabilities = setOf(io.allbus.core.model.Capability.NOTICES),
            netAllowlist = listOf("http://localhost:8080/path"),
        )
        val host = SandboxHostFunctions.forManifest(manifest, client(okHandler))
        assertEquals(listOf("http://localhost:8080/path"), host.netAllowlist)
    }
}
