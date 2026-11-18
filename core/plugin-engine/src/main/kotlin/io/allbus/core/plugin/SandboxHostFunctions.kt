package io.allbus.core.plugin

import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.HostFunctions
import io.allbus.core.backend.HostHttpRequest
import io.allbus.core.backend.HostHttpResponse
import io.allbus.core.backend.HostLogLevel
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import java.time.Clock
import java.util.concurrent.CancellationException
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** 宿主函数拒绝原因(经 PLUGIN_ERROR: 前缀归一到协议错误码)。 */
enum class HostRejectKind(val wire: String) {
    NETWORK("network"),
    TIMEOUT("timeout"),
    ALLOWLIST("allowlist"),
    INVALID("invalid"),
}

class PluginHostException(
    val kind: HostRejectKind,
    message: String,
    cause: Throwable? = null,
) : Exception("PLUGIN_ERROR:${kind.wire}:$message", cause)

/**
 * 沙箱宿主函数实现:插件唯一 I/O 面。
 * - httpRequest:manifest.netAllowlist(glob)强制;默认超时可被 spec.timeoutMs 覆盖;
 *   4xx/5xx **不抛**(返回 status 由插件判定 auth/empty);仅传输失败/超时/白名单违规抛 [PluginHostException];
 * - hmacSha256:密钥按名解析(SECRET 永不进入 JS 堆),HmacSHA256 → 小写 hex;
 * - log:自动前缀插件 id。
 * 线程安全:无状态 + 注入的 HttpClient。
 */
class SandboxHostFunctions(
    private val backendId: String,
    private val httpClient: HttpClient,
    private val secrets: Map<String, String> = emptyMap(),
    private val clock: Clock = Clock.systemUTC(),
    private val defaultTimeoutMs: Long = 10_000,
    private val logSink: (HostLogLevel, String) -> Unit = { _, _ -> },
    @Volatile var netAllowlist: List<String> = emptyList(),
) : HostFunctions {

    override suspend fun httpRequest(spec: HostHttpRequest): HostHttpResponse {
        // 空白名单 = deny-all(插件必须显式声明 net);这是沙箱的默认拒绝策略
        if (netAllowlist.none { globMatches(it, spec.url) }) {
            throw PluginHostException(
                HostRejectKind.ALLOWLIST,
                "URL 不在网络白名单内: ${spec.url}(白名单: $netAllowlist)",
            )
        }
        val timeoutMs = spec.timeoutMs ?: defaultTimeoutMs
        return try {
            withTimeout(timeoutMs) { execute(spec) }
        } catch (e: PluginHostException) {
            throw e
        } catch (e: TimeoutCancellationException) {
            throw PluginHostException(HostRejectKind.TIMEOUT, "请求超时(${timeoutMs}ms): ${spec.url}", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw PluginHostException(HostRejectKind.NETWORK, "传输失败: ${spec.url} (${e.message})", e)
        }
    }

    private suspend fun execute(spec: HostHttpRequest): HostHttpResponse {
        val response = httpClient.request(spec.url) {
            // 重定向可绕过初始 URL 的白名单校验;PluginLoader 的 HttpClient 必须配置
            // followRedirects = false(见 :app / :widget 组合根),让 3xx 原样返回给插件。
            this.method = httpMethodOf(spec.method)
            spec.headers.forEach { (k, v) -> header(k, v) }
            if (spec.body != null) setBody(spec.body)
        }
        val headers = response.headers.entries().associate { (k, v) -> k.lowercase() to v.joinToString(",") }
        return HostHttpResponse(
            status = response.status.value,
            headers = headers,
            body = response.bodyAsText(),
        )
    }

    override fun log(level: HostLogLevel, message: String) {
        logSink(level, "[$backendId] $message")
    }

    override suspend fun hmacSha256(secretName: String, data: ByteArray): ByteArray {
        val secret = secrets[secretName]
            ?: throw PluginHostException(HostRejectKind.INVALID, "未知密钥名: $secretName")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(data)
    }

    override fun now(): Long = clock.millis()

    companion object {
        /** 由 manifest 构造(netAllowlist 立即可用;SECRET 值经 ProviderConfig.secrets 传入)。 */
        fun forManifest(
            manifest: BackendManifest,
            httpClient: HttpClient,
            secrets: Map<String, String> = emptyMap(),
            logSink: (HostLogLevel, String) -> Unit = { _, _ -> },
        ): SandboxHostFunctions = SandboxHostFunctions(
            backendId = manifest.id.raw,
            httpClient = httpClient,
            secrets = secrets,
            netAllowlist = manifest.netAllowlist,
            logSink = logSink,
        )
    }
}

/** manifest.netAllowlist glob(如 "http://localhost:8080/" 加任意路径)→ 匹配;星号跨段匹配。 */
internal fun globMatches(glob: String, url: String): Boolean =
    glob.split("*").joinToString(".*") { Regex.escape(it) }.let { Regex(it).matches(url) }

private fun httpMethodOf(name: String): HttpMethod = HttpMethod(name.uppercase())
