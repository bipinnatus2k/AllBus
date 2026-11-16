package io.allbus.core.backend

import kotlinx.serialization.json.JsonObject

/** 插件包来源:ASSET=随应用内置;FILE=用户经 SAF 安装的文件。 */
data class PluginSource(
    val kind: SourceKind,
    val ref: String,
) {
    enum class SourceKind { ASSET, FILE }
}

/**
 * 插件引擎缝(docs/architecture.md §5):QuickJS 今天,WASM 未来只是第二个适配器。
 * 适配器只做一件事:load 出 [LoadedPlugin]。
 */
interface PluginEngine {
    suspend fun load(source: PluginSource, manifest: BackendManifest, host: HostFunctions): LoadedPlugin
}

/**
 * 已加载插件。**信封进、信封出,绝不外抛**:JS 异常/超时/坏 JSON 都必须归一为
 * `{v, ok:false, error}` 信封返回;close() 释放引擎资源(幂等)。
 */
interface LoadedPlugin : AutoCloseable {
    /** op 为协议能力 wire 名(如 "stop_arrivals");params 为 `{v, op, q, config}`。 */
    suspend fun call(op: String, params: JsonObject): JsonObject

    /** 诊断/健康检查通道:执行脚本并返回字符串化结果(失败返回 null,不抛)。 */
    suspend fun evaluateRaw(script: String): String?

    override fun close()
}

enum class HostLogLevel { DEBUG, INFO, WARN, ERROR }

data class HostHttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val timeoutMs: Long? = null,
)

data class HostHttpResponse(
    val status: Int,
    /** header 名统一小写。 */
    val headers: Map<String, String>,
    val body: String,
)

/**
 * 插件唯一 I/O 面(宿主函数)。实现方(Android 侧)负责:
 * - httpRequest:manifest.netAllowlist 强制校验;默认超时可被 spec.timeoutMs 覆盖;
 *   4xx/5xx **不抛**(返回 status 由插件判定 auth/empty),仅传输失败/取消/白名单违规抛;
 * - hmacSha256:密钥按名解析,宿主侧持有,永不进入插件 JS 堆;
 * - log:自动加插件 id 前缀;
 * - 协程取消必须在宿主函数边界检查并传播进引擎。
 */
interface HostFunctions {
    suspend fun httpRequest(spec: HostHttpRequest): HostHttpResponse

    fun log(level: HostLogLevel, message: String)

    suspend fun hmacSha256(secretName: String, data: ByteArray): ByteArray

    fun now(): Long
}
