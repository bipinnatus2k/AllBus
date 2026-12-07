package io.allbus.core.plugin.gtfs

import io.allbus.core.backend.RequestHook
import io.allbus.core.gtfs.dataset.FeedHookException
import io.allbus.core.gtfs.dataset.FeedRequest
import io.allbus.core.gtfs.dataset.FeedResponse
import io.allbus.core.gtfs.dataset.GtfsFeedFetcher
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 请求修饰钩子包装(docs/gtfs-native.md §10):静态与 RT 抓取共用——
 * fetch 前把请求交给钩子脚本(可增改 headers 与同 origin 的 path/query;origin 不可变,
 * 违规改写 → 请求失败并计日志);钩子异常 → FeedHookException(→ Err(Parse));
 * 401/403 → 带 authFailed 重入一次(宿主 TokenSession「自愈一次」语义)。
 * **声明式 auth 在钩子之后注入**(可覆盖钩子头;SECRET 原值永不进入钩子可见面,I5)。
 */
internal class HookedFetcher(
    private val inner: GtfsFeedFetcher,
    private val hook: RequestHook?,
) : GtfsFeedFetcher {

    override suspend fun fetch(
        request: FeedRequest,
        onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)?,
    ): FeedResponse {
        var req = applyHook(request, authFailed = false)
        var resp = inner.fetch(req, onProgress)
        if ((resp.status == 401 || resp.status == 403) && hook != null) {
            req = applyHook(request, authFailed = true)
            resp = inner.fetch(req, onProgress)
        }
        return resp
    }

    override suspend fun fetchToFile(
        request: FeedRequest,
        file: java.io.File,
        onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)?,
    ): FeedResponse {
        var req = applyHook(request, authFailed = false)
        var resp = inner.fetchToFile(req, file, onProgress)
        if ((resp.status == 401 || resp.status == 403) && hook != null) {
            req = applyHook(request, authFailed = true)
            resp = inner.fetchToFile(req, file, onProgress)
        }
        return resp
    }

    private suspend fun applyHook(request: FeedRequest, authFailed: Boolean): FeedRequest {
        val h = hook ?: return request
        val reqJson = buildJsonObject {
            put("url", request.url)
            put("method", "GET")
            put("headers", JsonObject(request.headers.mapValues { kotlinx.serialization.json.JsonPrimitive(it.value) }))
            put("authFailed", authFailed)
            // I5:SECRET 原值(authHeader/authQuery)绝不进入钩子可见面;声明式 auth 在钩子之后由宿主注入
        }
        val out = try {
            h.modifyRequest(reqJson)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LOGGER.warning("钩子异常: ${e.javaClass.simpleName}: ${e.message}")
            throw FeedHookException("钩子脚本异常: ${e.message}", e)
        }
        val headers = (out["headers"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.content } ?: request.headers
        val rewritten = out["url"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() } ?: request.url
        val url = if (originOf(rewritten) != originOf(request.url)) {
            LOGGER.warning("钩子 origin 违规被拒绝: ${KtorFeedFetcher.maskUrl(rewritten)}")
            throw FeedHookException("钩子改写 origin 违规")
        } else {
            rewritten
        }
        return request.copy(url = url, headers = headers)
    }

    private fun originOf(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url
        val rest = url.substring(schemeEnd + 3)
        return url.substring(0, schemeEnd + 3) + rest.substringBefore('/')
    }

    companion object {
        private val LOGGER = java.util.logging.Logger.getLogger("AllBus.Gtfs")
    }
}
