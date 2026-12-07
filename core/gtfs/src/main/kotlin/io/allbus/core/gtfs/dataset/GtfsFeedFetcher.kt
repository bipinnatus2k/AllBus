package io.allbus.core.gtfs.dataset

import java.io.File

/** feed 抓取请求;auth 注入参数由壳按声明解析(SECRET 宿主持有)。 */
data class FeedRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val authHeader: Pair<String, String>? = null,
    val authQuery: Pair<String, String>? = null,
    val etag: String? = null,
    /** 静态下载守卫:超过即中止(默认 null = 不限);docs §8.1 */
    val maxBytes: Long? = null,
    val timeoutMs: Long = 15_000,
)

/** feed 抓取响应;4xx/5xx 不抛(status 由壳映射错误),仅传输失败/取消抛。 */
data class FeedResponse(
    val status: Int,
    val etag: String?,
    val lastModified: String?,
    val bytes: ByteArray,
    /** 中间跳积累的响应头(诊断/测试用,如重定向后对端回显)。 */
    val headers: Map<String, String> = emptyMap(),
) {
    override fun equals(other: Any?): Boolean =
        other is FeedResponse &&
            status == other.status &&
            etag == other.etag &&
            lastModified == other.lastModified &&
            bytes.contentEquals(other.bytes) &&
            headers == other.headers

    override fun hashCode(): Int = status * 31 + (etag?.hashCode() ?: 0)
}

/**
 * feed 抓取端口(docs/gtfs-native.md §8.1):静态 zip(低频大文件,进度/条件请求)与
 * RT .pb(高频小文件)共用一个端口——差异在生命周期,归静态数据集与 RT store 所有,
 * 不在 HTTP 动作。适配器:KtorFeedFetcher(生产,在 :core:plugin-engine)+ Fake(测试)。
 */
interface GtfsFeedFetcher {
    suspend fun fetch(
        request: FeedRequest,
        onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)? = null,
    ): FeedResponse

    /**
     * 静态大文件下载:直接写入 [file],避免整包驻留内存(默认实现退化为 fetch + 落盘;
     * Ktor 实现覆盖为流式)。返回值的 `bytes` 为空,status/etag/headers 语义同 [fetch]。
     */
    suspend fun fetchToFile(
        request: FeedRequest,
        file: File,
        onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)? = null,
    ): FeedResponse {
        val response = fetch(request, onProgress)
        file.writeBytes(response.bytes)
        return response.copy(bytes = ByteArray(0))
    }
}

/** 钩子违规/异常载体(调用方归一为 Parse;docs/gtfs-native.md §10)。 */
class FeedHookException(detail: String, cause: Throwable? = null) : RuntimeException(detail, cause)

/** 下载体积超出上限(分类为不可重试,docs §8.1「无重试」)。 */
class FeedTooLargeException(val maxBytes: Long, url: String) :
    RuntimeException("下载体积超出上限($maxBytes): $url")
