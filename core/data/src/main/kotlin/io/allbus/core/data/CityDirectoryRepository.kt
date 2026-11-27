package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CachedDirectory
import io.allbus.core.backend.CityDirectoryCache
import io.allbus.core.backend.CityDirectoryProvider
import io.allbus.core.model.Capability
import io.allbus.core.model.CityInfo
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 城市目录查询结果(docs/multi-backend.md §6.1)。 */
sealed interface CityDirectory {
    /**
     * 可用目录。[stale] = 本次拉取失败、返回的是上次快照——UI 应给一条轻提示,
     * 但**不得**因此禁用选择器(目录是极稳定数据,一次网络失败不该让用户失去选城能力)。
     */
    data class Ready(val cities: List<CityInfo>, val stale: Boolean = false) : CityDirectory

    /** 从未成功取过且当前拉取失败:选择器降级为文本输入。 */
    data object Unavailable : CityDirectory

    /** 该后端未声明城市目录能力 = 单城市后端,不渲染选择器。 */
    data object NotApplicable : CityDirectory
}

/**
 * 城市目录仓库(docs/multi-backend.md §6.1):拉取 + TTL 缓存 + 失败降级。
 *
 * 行为契约:
 * - 未声明 [io.allbus.core.model.Capability.CITY_DIRECTORY] → [CityDirectory.NotApplicable];
 * - TTL([ttlMs],默认 24h)内直接回快照,不打网络;
 * - 超期或首次 → 拉取;成功则落缓存;
 * - 拉取失败 → **保留上次快照**返回 `Ready(stale = true)`;从未成功过 → [CityDirectory.Unavailable]。
 *
 * 这是浅外观(不是深模块):它不承担任何路由判断,只负责缓存生命周期与降级。
 */
class CityDirectoryRepository(
    private val registry: BackendRegistry,
    private val cache: CityDirectoryCache,
    private val clock: Clock,
    private val ttlMs: Long = DEFAULT_TTL_MS,
) {

    /** 每后端一把锁 + 一份内存快照:同屏多卡片/多次重组不重复拉取。 */
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val memory = java.util.concurrent.ConcurrentHashMap<String, CachedDirectory>()

    suspend fun directory(backendId: BackendId): CityDirectory {
        val backend = registry.backend(backendId) ?: return CityDirectory.NotApplicable
        // 能力声明是唯一权威:PluginBackend 恒实现接口,未声明能力的后端调它只会拿到 Unsupported。
        if (Capability.CITY_DIRECTORY !in backend.manifest.capabilities) return CityDirectory.NotApplicable
        val provider = backend as? CityDirectoryProvider ?: return CityDirectory.NotApplicable
        val key = backendId.raw
        val lock = locks.computeIfAbsent(key) { Mutex() }
        return lock.withLock {
            val now = clock.millis()
            val cached = memory[key] ?: cache.load(backendId)?.also { memory[key] = it }
            if (cached != null && now - cached.fetchedAtMs < ttlMs) {
                return@withLock CityDirectory.Ready(cached.cities)
            }
            when (val fetched = provider.cityDirectory()) {
                is TransitOutcome.Ok -> {
                    val entry = CachedDirectory(fetched.value, now)
                    memory[key] = entry
                    cache.store(backendId, entry)
                    CityDirectory.Ready(entry.cities)
                }
                // 失败保留上次快照:宁可用昨天的城市列表,也不要让用户无法选城
                is TransitOutcome.Err ->
                    if (cached != null) CityDirectory.Ready(cached.cities, stale = true) else CityDirectory.Unavailable
            }
        }
    }

    /** 插件启停/安装后清空内存快照(持久层保留,下次按 TTL 复用)。 */
    fun invalidateMemory() = memory.clear()

    private companion object {
        const val DEFAULT_TTL_MS = 24 * 60 * 60 * 1000L
    }
}
