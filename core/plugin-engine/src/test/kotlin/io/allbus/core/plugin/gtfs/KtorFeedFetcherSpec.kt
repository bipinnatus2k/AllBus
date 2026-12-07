package io.allbus.core.plugin.gtfs

import io.allbus.core.gtfs.dataset.FeedRequest
import io.allbus.core.gtfs.dataset.FeedResponse
import io.allbus.core.gtfs.dataset.GtfsFeedFetcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * feed 抓取端口(docs/gtfs-native.md §8.1):条件请求、auth 注入(header/query)、
 * 重定向策略(同 origin 重发 auth / 跨 origin 剥离 / 上限 3)、进度回调。
 */
class KtorFeedFetcherSpec {

    private val requests = mutableListOf<String>() // "method url | headers"

    private fun client(handler: (url: String, headers: Map<String, String>) -> MockResponseData): HttpClient =
        HttpClient(
            MockEngine { request ->
                val url = request.url.toString()
                val headers = request.headers.entries().associate { it.key.lowercase() to it.value.joinToString(",") }
                requests += "url=$url if-none-match=${headers["if-none-match"] ?: "-"} x-api-key=${headers["x-api-key"] ?: "-"}"
                val r = handler(url, headers)
                respond(
                    content = r.body,
                    status = HttpStatusCode.fromValue(r.status),
                    headers = headersOf(*r.headers.map { (k, v) -> k to listOf(v) }.toTypedArray()),
                )
            },
        ) {
            followRedirects = false // 与生产客户端同配:重定向由 fetcher 显式处理(§8.1)
        }

    private class MockResponseData(val status: Int, val body: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap())

    @Test
    fun `query注入与header注入`() = runTest {
        val c = client { url, _ ->
            MockResponseData(200, "ok".toByteArray())
        }
        val f = KtorFeedFetcher(c)
        val r1 = f.fetch(FeedRequest(url = "https://a.org/rt", authQuery = "apikey" to "s3cret"))
        assertEquals(200, r1.status)
        assertTrue(requests.last().startsWith("url=https://a.org/rt?apikey=s3cret"))
        val r2 = f.fetch(FeedRequest(url = "https://a.org/rt", authHeader = "x-api-key" to "h1"))
        assertEquals(200, r2.status)
        assertTrue(requests.last().contains("x-api-key=h1"))
    }

    @Test
    fun `条件请求_ETag与304`() = runTest {
        var first = true
        val c = client { url, headers ->
            if (headers["if-none-match"] == "W/\"abc\"") {
                MockResponseData(304)
            } else {
                MockResponseData(200, "zip".toByteArray(), mapOf(HttpHeaders.ETag to "W/\"abc\"")).also { first = !first }
            }
        }
        val f = KtorFeedFetcher(c)
        val r1 = f.fetch(FeedRequest(url = "https://a.org/static.zip", etag = null))
        assertEquals("W/\"abc\"", r1.etag)
        val r2 = f.fetch(FeedRequest(url = "https://a.org/static.zip", etag = "W/\"abc\""))
        assertEquals(304, r2.status)
    }

    @Test
    fun `重定向_同origin重发auth_跨origin剥离`() = runTest {
        val c = client { url, headers ->
            when {
                url.startsWith("https://a.org/move") -> MockResponseData(302, headers = mapOf(HttpHeaders.Location to "https://a.org/dest"))
                url.startsWith(
                    "https://a.org/dest",
                ) -> MockResponseData(200, headers = mapOf("Seen-Auth" to (headers["x-api-key"] ?: "none")))
                url.startsWith(
                    "https://b.org/dest",
                ) -> MockResponseData(200, headers = mapOf("Seen-Auth" to (headers["x-api-key"] ?: "none")))
                url.startsWith(
                    "https://a.org/cross",
                ) -> MockResponseData(302, headers = mapOf(HttpHeaders.Location to "https://b.org/dest"))
                else -> error("unexpected $url")
            }
        }
        val f = KtorFeedFetcher(c)
        // 同 origin:重发 auth
        val same = f.fetch(FeedRequest(url = "https://a.org/move", authHeader = "x-api-key" to "K1"))
        assertEquals(200, same.status)
        assertEquals("K1", same.headers["seen-auth"])
        // 跨 origin:剥离 auth
        val cross = f.fetch(FeedRequest(url = "https://a.org/cross", authHeader = "x-api-key" to "K2"))
        assertEquals(200, cross.status)
        assertEquals("none", cross.headers["seen-auth"])
    }

    @Test
    fun `重定向环_上限3_抛传输异常`() = runTest {
        val c = client { url, _ -> MockResponseData(302, headers = mapOf(HttpHeaders.Location to "https://a.org/loop")) }
        val f = KtorFeedFetcher(c)
        val err = runCatching { f.fetch(FeedRequest(url = "https://a.org/loop")) }
        assertTrue(err.exceptionOrNull() != null)
    }

    @Test
    fun `进度回调_已知与未知总长`() = runTest {
        val c = client { _, _ -> MockResponseData(200, ByteArray(10_000), mapOf(HttpHeaders.ContentLength to "10000")) }
        val f = KtorFeedFetcher(c)
        val seen = mutableListOf<Pair<Long, Long?>>()
        f.fetch(FeedRequest(url = "https://a.org/big.zip"), onProgress = { soFar, total -> seen.add(soFar to total) })
        assertTrue(seen.last().first == 10_000L)
        assertEquals(10_000L, seen.last().second)
    }

    @Test
    fun `maskUrl_掩码auth参数`() {
        assertEquals("https://a.org/rt?apikey=***", KtorFeedFetcher.maskUrl("https://a.org/rt?apikey=s3cret"))
        assertEquals("https://a.org/rt", KtorFeedFetcher.maskUrl("https://a.org/rt"))
    }
}
