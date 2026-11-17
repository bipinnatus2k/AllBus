package io.allbus.core.backend

import io.allbus.core.model.TransitOutcome
import kotlinx.serialization.json.JsonObject

/**
 * 原生协议族工厂 SPI(docs/gtfs-native.md §6.1)。
 * 协议族 = manifest.protocol 去掉 /major 的前缀(如 "allbus.gtfs");NATIVE manifest 按族分派到工厂。
 * 今天两个适配器:GtfsBackendFactory(:core:plugin-engine)与测试 Fake。
 */
interface NativeBackendFactory {

    /** 服务的协议族,如 "allbus.gtfs"(不含 /major)。 */
    val protocolFamily: String

    /**
     * 纯校验:协议族声明块/能力派生/交叉校验(如 auth.setting 必须指向 SECRET)。不碰网络、不构建后端。
     * peek 与 load 共用 → 声明块错误尽早以可读 Parse 出现。
     */
    fun validate(manifest: BackendManifest): TransitOutcome<Unit>

    /**
     * 构造后端。快速返回、不抛;重活(下载/摄入)由后端在自身注入的 scope 上做,
     * 未就绪的调用以 Err(Network) 自愈(PollEngine 节奏驱动重试)。
     * [manifest] 为解析产物(declaration 携带声明块原文);工厂负责按声明派生 capabilities
     * 并在后端自身 manifest 上体现(协商读 backend.manifest)。
     */
    suspend fun create(
        manifest: BackendManifest,
        config: ProviderConfig,
        hook: RequestHook?,
    ): TransitOutcome<TransitBackend>
}

/**
 * 请求修饰钩子桥(gtfs 包 entry 提供,docs/gtfs-native.md §10):宿主在每次 feed fetch 前调用,
 * JS 可增改 headers 与 url 的 path/query;**origin 不可变**由宿主强制;authFailed=true 表示上次
 * 401/403,钩子应刷新凭据(宿主 TokenSession「自愈一次」语义:重入一次后仍失败 → Err(Auth))。
 */
interface RequestHook {
    suspend fun modifyRequest(request: JsonObject): JsonObject
}
