package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.TransitBackend

/**
 * 后端选择策略:从协商后的状态列表里挑出激活后端(默认第一个 Active;
 * 真实实现由 :core:datastore 提供「用户激活的后端」)。
 */
fun interface BackendSelector {
    suspend fun activeId(states: List<BackendState>): BackendId?
}

/**
 * 后端注册表:内置原生后端 + 动态插件(经 pluginProvider 惰性加载)统一协商。
 * 协商 = manifest 即协商,无握手(docs/architecture.md §4)。
 */
class BackendRegistry(
    private val nativeBackends: List<TransitBackend>,
    private val pluginProvider: suspend () -> List<TransitBackend> = { emptyList() },
) {

    /** 全部后端协商状态(供设置页:Active(manifest, granted) / Disabled(reason))。 */
    suspend fun states(): List<BackendState> =
        (nativeBackends + pluginProvider()).map { Negotiation.negotiate(it.manifest) }

    /** 解析当前激活后端;无可用后端返回 null。 */
    suspend fun active(selector: BackendSelector): Pair<BackendState.Active, TransitBackend>? {
        val backends = nativeBackends + pluginProvider()
        val negotiated = backends.associateWith { Negotiation.negotiate(it.manifest) }
        val actives = negotiated.filterValues { it is BackendState.Active }
        if (actives.isEmpty()) return null
        val chosenId = selector.activeId(negotiated.values.toList())
            ?: actives.keys.first().manifest.id
        val entry = actives.entries.firstOrNull { it.key.manifest.id == chosenId } ?: return null
        return (entry.value as BackendState.Active) to entry.key
    }
}
