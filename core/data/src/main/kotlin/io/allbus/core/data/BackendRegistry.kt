package io.allbus.core.data

import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CityScopedBackend
import io.allbus.core.backend.CoverageReporter
import io.allbus.core.backend.CoverageSource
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

/**
 * 站点城市选择(docs/multi-backend.md §7.2):**只对声明了 `city` 块的后端**被询问。
 *
 * 返回具体 cityId(已把 [io.allbus.core.backend.CITY_AUTO] 解析成实际城市),或 null =
 * 当前无法确定城市(无定位/无自动匹配/用户未选)。null 时该后端**不产出 site**——
 * 宁可"未确定城市",也不要拿作者填的默认城市乱查。
 */
fun interface CitySelector {
    suspend fun cityFor(backend: TransitBackend): String?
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
    /** 聚合型后端的当前城市;null(默认)= 全部按单城市处理(等于 P1 之前的行为)。 */
    private val citySelector: CitySelector? = null,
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
        return Negotiation.negotiate(
            b.manifest,
            preparation = (b as? PreparationReporter)?.preparation(),
            coverage = coverageOf(b),
        )
    }

    /** 全部后端协商状态(供设置页:Active(manifest, granted, preparation?, coverage?) / Disabled(reason))。 */
    suspend fun states(): List<BackendState> =
        (nativeBackends + pluginBackends()).map { stateOf(it) }

    /** 按 id 取后端实例(城市目录/按 site 解析用);不存在或已禁用 → null。 */
    suspend fun backend(id: BackendId): TransitBackend? {
        val backend = (nativeBackends + pluginBackends()).firstOrNull { it.manifest.id == id } ?: return null
        return backend.takeIf { stateOf(it) is BackendState.Active }
    }

    /**
     * 全部可查询站点(docs/multi-backend.md §7.1):每个激活后端一条。
     *
     * **只物化当前城市**,不物化全部城市——否则 300 城的聚合后端会让每次搜索变成 300 路扇出。
     * 聚合型后端(声明了 `city` 块)经 [CitySelector] 取当前城市后 `withConfig` 派生视图;
     * 派不出来(未确定城市/非 [CityScopedBackend])→ 该后端**不产出 site**(诚实降级)。
     * 单城市后端 `backend === 原实例`。
     */
    suspend fun activeSites(): List<SiteHandle> =
        (nativeBackends + pluginBackends())
            .filter { stateOf(it) is BackendState.Active }
            .mapNotNull { siteOf(it) }

    /** 按 site 取后端视图:存在且激活才返回;聚合型用该 site 的城市派生 config 视图。 */
    suspend fun backendFor(site: SiteId): TransitBackend? {
        val backend = backend(site.backendId) ?: return null
        if (site.cityId == null) return backend
        val scoped = backend as? CityScopedBackend ?: return null
        return scoped.withConfig(cityOverrides(backend, site.cityId))
    }

    private suspend fun siteOf(backend: TransitBackend): SiteHandle? {
        val cityParam = backend.manifest.cityParam
        // 单城市后端:无需问选择器,也不该因为"没定位"而消失
        if (cityParam == null) return SiteHandle(SiteId(backend.manifest.id), backend)
        val cityId = citySelector?.cityFor(backend) ?: return null
        val scoped = backend as? CityScopedBackend ?: return null
        return SiteHandle(SiteId(backend.manifest.id, cityId), scoped.withConfig(cityOverrides(backend, cityId)))
    }

    private fun cityOverrides(backend: TransitBackend, cityId: String): Map<String, String> =
        backend.manifest.cityParam?.let { mapOf(it to cityId) }.orEmpty()

    /**
     * 覆盖元数据采样:manifest `scope.bounds`(作者声明)→ reporter(原生族派生)→ UNKNOWN。
     * 声明值优先于派生值(作者显式覆盖派生结果);名称回退 `scope.city` → reporter → manifest.name。
     * 结果随 [BackendState.Active.coverage] 一起流出,不另设查询入口。
     */
    private fun coverageOf(backend: TransitBackend): BackendCoverage {
        val manifest = backend.manifest
        val declared = manifest.scope.bounds
        val reported = (backend as? CoverageReporter)?.coverage()
        val label = manifest.scope.city ?: reported?.cityLabel ?: manifest.name
        return when {
            declared != null -> BackendCoverage(declared, label, CoverageSource.DECLARED)
            reported?.bounds != null -> reported.copy(cityLabel = label)
            else -> BackendCoverage(null, label, reported?.source ?: CoverageSource.UNKNOWN)
        }
    }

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
