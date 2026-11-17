package io.allbus.core.backend

import io.allbus.core.model.Capability

/** 后端标识(不透明;原生内置或插件 id)。 */
@JvmInline
value class BackendId(val raw: String) {
    init {
        require(raw.isNotBlank()) { "BackendId 不能为空白" }
    }

    override fun toString(): String = raw
}

/** 插件引擎类型。 */
enum class EngineKind { NATIVE, QUICKJS }

/** 后端生效范围(多城市预留)。 */
data class Scope(
    val city: String? = null,
    val region: String? = null,
)

enum class SettingKind {
    TEXT,
    ENDPOINT,
    TOGGLE,

    /** 宿主专用密钥:只经 host.crypto 按名解析,永不进入插件 JS 堆。 */
    SECRET,

    /** 配置型密码:登录类插件需要读取原值(经 p.config 注入),但仍按密码掩码显示。 */
    PASSWORD,
}

/**
 * 用户可配置项声明。SECRET 宿主侧持有、只按名解析;PASSWORD 会进入插件 config
 * (登录表单需要原值),二者都不明文落日志(docs/plugin-authoring.md §2)。
 */
data class SettingSpec(
    val key: String,
    val title: String,
    val kind: SettingKind,
    val required: Boolean = false,
    val default: String? = null,
)

/** 激活后端时注入的配置;SECRET 仅宿主可见,configSecrets(PASSWORD)会进插件 config。 */
data class ProviderConfig(
    val values: Map<String, String> = emptyMap(),
    val secrets: Map<String, String> = emptyMap(),
    val configSecrets: Map<String, String> = emptyMap(),
) {
    fun value(key: String): String? = values[key]
    fun secret(key: String): String? = secrets[key]
    fun configSecret(key: String): String? = configSecrets[key]
}

/**
 * 后端 manifest(manifest 即协商,无运行时握手)。
 */
data class BackendManifest(
    val id: BackendId,
    val name: String,
    val version: String,
    /** 协议标识,如 "allbus.transit/1";major 钉死。 */
    val protocol: String,
    val engine: EngineKind,
    val capabilities: Set<Capability>,
    /** 能力 → 建议轮询间隔(秒),advisory。 */
    val pollHintSeconds: Map<Capability, Int> = emptyMap(),
    /** JS 插件的网络白名单(glob);NATIVE 后端自管,留空。 */
    val netAllowlist: List<String> = emptyList(),
    val settings: List<SettingSpec> = emptyList(),
    val scope: Scope = Scope(),
    val minHostApi: Int = 1,
    /** 插件入口文件名(ASSET/FILE 包内);NATIVE 无意义。 */
    val entry: String = "main.js",
) {
    init {
        require(protocol.substringBefore('/').isNotBlank()) { "protocol 必须形如 \"allbus.transit/1\"" }
        require(name.isNotBlank()) { "manifest name 不能为空白" }
        require(version.isNotBlank()) { "manifest version 不能为空白" }
    }
}

/** 协商结果:激活(含授予权限的 manifest 副本)或禁用(含原因,供设置页展示)。 */
sealed interface BackendState {
    data class Active(
        val manifest: BackendManifest,
        /** 协商后的实际可用能力(manifest ∩ 宿主)。 */
        val granted: Set<Capability>,
    ) : BackendState

    data class Disabled(
        val id: BackendId,
        val reason: String,
    ) : BackendState
}
