package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PreparationReporter
import io.allbus.core.backend.TransitBackend
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 后端选择策略:从协商后的状态列表里挑出激活后端(默认第一个 Active;
 * 真实实现由 :core:datastore 提供「用户激活的后端」)。
 */
fun interface BackendSelector {
    suspend fun activeId(states: List<BackendState>): BackendId?
}

/** 动态插件后端 + 释放钩子(关闭 QuickJS runtime)。 */
class RegisteredPlugin(
    val backend: TransitBackend,
    private val onClose: () -> Unit = {},
) : AutoCloseable {
    override fun close() = onClose()
}

/**
 * 后端注册表:内置原生后端 + 动态插件(经 pluginProvider 惰性加载)统一协商。
 * 插件只在首次访问时加载并缓存;设置变更后调用 [invalidate] 释放旧 runtime 再重载,
 * 避免每次 `states()/active()` 都创建新的 QuickJS runtime。
 */
class BackendRegistry(
    private val nativeBackends: List<TransitBackend>,
    private val pluginProvider: suspend () -> List<RegisteredPlugin> = { emptyList() },
) {

    private val cacheMutex = Mutex()
    private var cachedPlugins: List<RegisteredPlugin>? = null

    private suspend fun pluginBackends(): List<TransitBackend> = cacheMutex.withLock {
        val plugins = cachedPlugins ?: pluginProvider().also { cachedPlugins = it }
        plugins.map { it.backend }
    }

    /** 单一协商入口(states 与 active 共用;含准备态透传,docs/gtfs-native.md §6.2)。 */
    private fun stateOf(b: TransitBackend): BackendState {
        // 预协商失败的原生占位后端:展示具体原因(声明校验错误),而非泛化能力错误
        val disabledReason = (b as? ManifestOnlyBackend)?.disabledReason
        if (disabledReason != null) return BackendState.Disabled(b.manifest.id, disabledReason)
        return Negotiation.negotiate(b.manifest, preparation = (b as? PreparationReporter)?.preparation())
    }

    /** 全部后端协商状态(供设置页:Active(manifest, granted, preparation?) / Disabled(reason))。 */
    suspend fun states(): List<BackendState> =
        (nativeBackends + pluginBackends()).map { stateOf(it) }

    /** 解析当前激活后端;无可用后端返回 null。选择器指向已禁用/未知后端时回退到第一个可用后端。 */
    suspend fun active(selector: BackendSelector): Pair<BackendState.Active, TransitBackend>? {
        val backends = nativeBackends + pluginBackends()
        val negotiated = backends.associateWith { stateOf(it) }
        val actives = negotiated.filterValues { it is BackendState.Active }
        if (actives.isEmpty()) return null
        val chosenId = selector.activeId(negotiated.values.toList())
        val entry = actives.entries.firstOrNull { it.key.manifest.id == chosenId }
            ?: actives.entries.first()
        return (entry.value as BackendState.Active) to entry.key
    }

    /** 插件启停/配置变更后调用:释放旧插件并强制下次访问重新加载。 */
    suspend fun invalidate() {
        val old = cacheMutex.withLock {
            val current = cachedPlugins
            cachedPlugins = null
            current
        }
        old?.forEach { runCatching { it.close() } }
    }

    suspend fun close() = invalidate()
}
