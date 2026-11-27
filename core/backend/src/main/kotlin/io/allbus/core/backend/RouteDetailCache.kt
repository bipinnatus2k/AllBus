package io.allbus.core.backend

import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import java.util.Collections
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 线路详情缓存:CapabilityResolver 推导与「目录→详情」链路的共享缓存。
 * 静态数据按 TTL 过期;错误不缓存(下次取数重试)。
 *
 * 每个后端一个访问序 LRU(容量 [maxEntriesPerBackend]):长期浏览不会让详情/互斥锁无限增长。
 */
class RouteDetailCache(
    private val clock: Clock,
    private val ttlMs: Long = 60_000,
    private val maxEntriesPerBackend: Int = 200,
) {

    private data class Entry(val detail: RouteDetail, val fetchedAtMs: Long)

    private val byBackend = java.util.concurrent.ConcurrentHashMap<String, MutableMap<String, Entry>>()
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    private fun cacheFor(backendId: String): MutableMap<String, Entry> =
        byBackend.computeIfAbsent(backendId) {
            Collections.synchronizedMap(
                object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>): Boolean =
                        size > maxEntriesPerBackend
                },
            )
        }

    suspend fun getOrFetch(backend: TransitBackend, routeId: RouteId): TransitOutcome<RouteDetail> =
        fetch(backend, cacheScopeKey(backend, null), routeId)

    /**
     * 按站点分桶取详情(docs/multi-backend.md §7)。
     *
     * [cityId] 必须参与缓存键:聚合型后端同一 routeId 在不同城市是不同线路
     * (车来了的 id 就是线路名,"71" 上海与北京都有)——只按 backendId 分桶会让
     * 切城后读到上一座城市的线路详情。
     */
    suspend fun getOrFetch(
        backend: TransitBackend,
        cityId: String?,
        routeId: RouteId,
    ): TransitOutcome<RouteDetail> = fetch(backend, cacheScopeKey(backend, cityId), routeId)

    private suspend fun fetch(
        backend: TransitBackend,
        scopeKey: String,
        routeId: RouteId,
    ): TransitOutcome<RouteDetail> {
        val scope = cacheFor(scopeKey)
        val lock = locks.computeIfAbsent("$scopeKey\u0000${routeId.raw}") { Mutex() }
        // 单飞:同一 scope+route 的并发请求只发一次,后到者命中缓存
        return lock.withLock {
            val now = clock.millis()
            scope[routeId.raw]?.let { entry ->
                if (now - entry.fetchedAtMs < ttlMs) return@withLock TransitOutcome.Ok(entry.detail)
            }
            when (val fetched = backend.routeDetail(routeId)) {
                is TransitOutcome.Ok -> {
                    // 时间戳在请求完成后采样,慢请求不会缩短 TTL
                    scope[routeId.raw] = Entry(fetched.value, clock.millis())
                    fetched
                }
                is TransitOutcome.Err -> fetched
            }
        }
    }

    fun invalidate(backendId: BackendId, routeId: RouteId? = null) {
        // 该后端**全部城市**桶;invalidate 语义是"这个后端的静态数据可能变了"
        val keys = byBackend.keys.filter { it == backendId.raw || it.startsWith("${backendId.raw}\u0000") }
        if (routeId == null) {
            keys.forEach { byBackend.remove(it) }
        } else {
            keys.forEach { byBackend[it]?.remove(routeId.raw) }
        }
    }

    /** 全部后端配置/启停变化后清空(线路静态数据可能随后端切换而变)。 */
    fun clear() {
        byBackend.clear()
        locks.clear()
    }

    /** 缓存分桶键:单城市后端沿用 backendId(与旧行为一致);有城市则追加段。 */
    private fun cacheScopeKey(backend: TransitBackend, cityId: String?): String =
        if (cityId == null) backend.manifest.id.raw else "${backend.manifest.id.raw}\u0000$cityId"
}
