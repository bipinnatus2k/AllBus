package io.allbus.core.backend

import io.allbus.core.model.Capability

/**
 * 静态协商:manifest ∩ 宿主。插件是文件不是对端,无运行时握手(docs/architecture.md §4)。
 * 协议匹配 = 族 + major 双匹配(docs/gtfs-native.md §6.2):
 * 族不在宿主表 → Disabled(**未知协议永不执行**,修复旧实现只比 major 数字、
 * "allbus.gtfs/1" 会溜进 QuickJS 装载路径的洞)。
 */
object Negotiation {

    /** 宿主支持的协议族 → 族内 major。族内只加可选字段;破坏性变更 = 新 major。 */
    val HOST_PROTOCOLS: Map<String, Int> = mapOf(
        "allbus.transit" to HOST_PROTOCOL_MAJOR,
        "allbus.gtfs" to 1,
    )

    /** transit 族宿主 major(既有引用保留:JS 插件协议、旧测试消息)。 */
    const val HOST_PROTOCOL_MAJOR = 1
    const val HOST_PROTOCOL = "allbus.transit/$HOST_PROTOCOL_MAJOR"

    /** 宿主当前支持的宿主函数集版本(minHostApi 校验)。 */
    const val HOST_API = 1

    fun negotiate(
        manifest: BackendManifest,
        hostCaps: Set<Capability> = Capability.entries.toSet(),
        preparation: BackendPreparation? = null,
        coverage: BackendCoverage? = null,
    ): BackendState {
        val family = manifest.protocol.substringBefore('/')
        val major = manifest.protocol.substringAfterLast('/')
        val hostMajor = HOST_PROTOCOLS[family]
            ?: return BackendState.Disabled(
                manifest.id,
                "协议族 $family 不受支持(宿主: ${HOST_PROTOCOLS.keys.joinToString("/")})",
            )
        if (major != hostMajor.toString()) {
            return BackendState.Disabled(
                manifest.id,
                "协议版本 ${manifest.protocol} 不受支持(宿主: $family/$hostMajor)",
            )
        }
        if (manifest.minHostApi > HOST_API) {
            return BackendState.Disabled(
                manifest.id,
                "要求宿主 API ${manifest.minHostApi},当前 $HOST_API",
            )
        }
        val granted = manifest.capabilities intersect hostCaps
        // NATIVE 族能力由工厂从声明派生(allbus.gtfs §5.2):manifest 里**空 caps** 是合法输入,
        // 装载后 backend.manifest 才带派生能力。作者显式声明了能力却与宿主无交集仍 Disabled;
        // QUICKJS 也仍要求作者显式声明能力。
        val nativeDerivesCaps = manifest.engine == EngineKind.NATIVE && manifest.capabilities.isEmpty()
        if (granted.isEmpty() && !nativeDerivesCaps) {
            return BackendState.Disabled(manifest.id, "无可用能力(manifest 声明: ${manifest.capabilities})")
        }
        return BackendState.Active(manifest.copy(capabilities = granted), granted, preparation, coverage)
    }
}
