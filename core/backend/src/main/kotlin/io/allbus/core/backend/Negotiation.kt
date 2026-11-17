package io.allbus.core.backend

import io.allbus.core.model.Capability

/**
 * 静态协商:manifest ∩ 宿主。插件是文件不是对端,无运行时握手(docs/architecture.md §4)。
 */
object Negotiation {

    /** 宿主支持的协议 major。major 内只加可选字段;破坏性变更 = 新 major。 */
    const val HOST_PROTOCOL_MAJOR = 1
    const val HOST_PROTOCOL = "allbus.transit/$HOST_PROTOCOL_MAJOR"

    /** 宿主当前支持的宿主函数集版本(minHostApi 校验)。 */
    const val HOST_API = 1

    fun negotiate(
        manifest: BackendManifest,
        hostCaps: Set<Capability> = Capability.entries.toSet(),
    ): BackendState {
        val protocolMajor = manifest.protocol.substringAfterLast('/')
        if (protocolMajor != "$HOST_PROTOCOL_MAJOR") {
            return BackendState.Disabled(manifest.id, "协议版本 ${manifest.protocol} 不受支持(宿主: $HOST_PROTOCOL)")
        }
        if (manifest.minHostApi > HOST_API) {
            return BackendState.Disabled(
                manifest.id,
                "要求宿主 API ${manifest.minHostApi},当前 $HOST_API",
            )
        }
        val granted = manifest.capabilities intersect hostCaps
        if (granted.isEmpty()) {
            return BackendState.Disabled(manifest.id, "无可用能力(manifest 声明: ${manifest.capabilities})")
        }
        return BackendState.Active(manifest.copy(capabilities = granted), granted)
    }
}
