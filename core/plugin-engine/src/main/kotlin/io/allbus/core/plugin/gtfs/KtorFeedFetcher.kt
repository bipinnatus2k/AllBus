package io.allbus.core.plugin.gtfs

import io.allbus.core.gtfs.dataset.FeedRequest
import io.allbus.core.gtfs.dataset.FeedResponse
import io.allbus.core.gtfs.dataset.FeedTooLargeException
import io.allbus.core.gtfs.dataset.GtfsFeedFetcher
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.utils.io.readAvailable

/**
 * Ktor 实现(docs/gtfs-native.md §8.1):复用宿主 HttpClient(不跟随重定向);
 * 重定向策略 = 同 origin 重发 auth、跨 origin 剥离 auth(凭据化重定向同一条浏览器规则)、上限 3 跳;
 * 条件请求 If-None-Match;进度按块回调;key 一律掩码。
 *
 * 静态大文件走 [fetchToFile] 直接流式落盘;RT 小文件走 [fetch] 缓冲区。
 */
class KtorFeedFetcher(private val client: HttpClient) : GtfsFeedFetcher {

    override suspend fun fetch(
        request: FeedRequest,
        onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)?,
    ): FeedResponse = execute(request, onProgress, file = null)

    override suspend fun fetchToFile(
        request: FeedRequest,
        file: java.io.File,
        onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)?,
    ): FeedResponse = execute(request, onProgress, file)

    private suspend fun execute(
        request: FeedRequest,
        onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)?,
        file: java.io.File?,
    ): FeedResponse {
        var url = buildUrl(request.url, request.authQuery)
        var authHeader = request.authHeader
        // 跨域重定向后本跳应发送的头(钩子头同属调用方面:跨域一并剥离,docs §8.1
        // 「跨 origin 剥离鉴权」——钩子可注入任意头,其中可能携带凭据)
        var headers = request.headers
        var redirects = 0
        var lastHeaders: Map<String, String> = emptyMap()
        while (true) {
            val response = client.get(url) {
                // 机构礼貌 UA(docs §8.1);调用方显式覆盖优先
                if (headers.keys.none { it.equals(HttpHeaders.UserAgent, ignoreCase = true) }) {
                    header(HttpHeaders.UserAgent, USER_AGENT)
                }
                headers.forEach { (k, v) -> header(k, v) }
                authHeader?.let { (name, value) -> header(name, value) }
                request.etag?.let { header(HttpHeaders.IfNoneMatch, it) }
                // timeoutMs 为 advisory:超时由共享客户端 callTimeout 统一管(Ktor per-request timeout 需客户端装 HttpTimeout 插件)
            }
            lastHeaders = response.headers.entries().associate { it.key.lowercase() to it.value.joinToString(",") }
            val location = response.headers[HttpHeaders.Location]
            if (response.status.value in 300..399 && location != null) {
                if (++redirects > 3) throw IllegalStateException("重定向超过 3 跳: ${maskUrl(url)}")
                val target = resolveRedirect(url, location)
                // 跨 origin 剥离 auth(header 与 query 注入都剥)与钩子头(仅留安全白名单)
                if (originOf(target) != originOf(url)) {
                    authHeader = null
                    headers = headers.filterKeys { it in CROSS_ORIGIN_SAFE_HEADERS }
                    url = target // 目标 URL 来自对端 Location,不带原 query 之外的内容
                } else {
                    url = buildUrl(target, request.authQuery)
                }
                continue
            }
            val channel = response.bodyAsChannel()
            val contentLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            val bufferOut = if (file == null) java.io.ByteArrayOutputStream() else null
            val fileOut = file?.outputStream()?.buffered()
            var soFar = 0L
            try {
                // 复用同一块缓冲:避免每 64KB 一次 ByteArray 分配(大 zip 曾经每块一块)
                val buffer = ByteArray(READ_BUFFER_BYTES)
                while (!channel.isClosedForRead) {
                    val n = channel.readAvailable(buffer, 0, buffer.size)
                    if (n <= 0) break
                    if (bufferOut != null) bufferOut.write(buffer, 0, n) else fileOut?.write(buffer, 0, n)
                    soFar += n
                    // 静态下载守卫:超过上限即中止(不必等摄入期才发现,docs §8.1)
                    val maxBytes = request.maxBytes
                    if (maxBytes != null && soFar > maxBytes) {
                        throw FeedTooLargeException(maxBytes, maskUrl(url))
                    }
                    onProgress?.invoke(soFar, contentLength)
                }
            } finally {
                fileOut?.close()
            }
            return FeedResponse(
                status = response.status.value,
                etag = lastHeaders[HttpHeaders.ETag.lowercase()] ?: lastHeaders[HttpHeaders.ETag],
                lastModified = lastHeaders[HttpHeaders.LastModified.lowercase()],
                bytes = bufferOut?.toByteArray() ?: ByteArray(0),
                headers = lastHeaders,
            )
        }
    }

    private fun buildUrl(base: String, authQuery: Pair<String, String>?): String {
        val builder = URLBuilder(base)
        authQuery?.let { (name, value) -> builder.parameters[name] = value }
        return builder.buildString()
    }

    private fun resolveRedirect(current: String, location: String): String {
        val loc = location.trim()
        if (loc.startsWith("http://") || loc.startsWith("https://")) return loc
        if (loc.startsWith("/")) return "${originOf(current)}$loc"
        return "${current.substringBeforeLast('/')}/$loc"
    }

    /** 字符串级 origin(scheme://authority),避免 URLBuilder 默认端口语义差异。 */
    private fun originOf(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url
        val rest = url.substring(schemeEnd + 3)
        return url.substring(0, schemeEnd + 3) + rest.substringBefore('/')
    }

    companion object {
        private const val READ_BUFFER_BYTES = 64 * 1024

        /** 跨域重定向仍会发送的非敏感头(其余一概剥离;Accept-Language 类协商头够用)。 */
        private val CROSS_ORIGIN_SAFE_HEADERS = setOf(HttpHeaders.AcceptLanguage, HttpHeaders.UserAgent)

        // 机构礼貌 UA(docs §8.1)
        const val USER_AGENT = "AllBus-Android/1.0 (+GTFS; +local testing)"

        /** query 掩码逻辑预编译(每次请求每跳都会调用)。 */
        private val QUERY_MASK_RE = Regex("([?&][^=&]+)=([^&]+)")

        /** 日志/诊断用:query 参数值一律掩码(docs/gtfs-native.md §9)。 */
        fun maskUrl(url: String): String = url.replace(QUERY_MASK_RE) { m ->
            "${m.groupValues[1]}=***"
        }
    }
}
