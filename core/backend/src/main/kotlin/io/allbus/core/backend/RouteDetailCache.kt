package io.allbus.core.backend

import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 线路详情缓存:CapabilityResolver 推导与「目录→详情」链路的共享缓存。
 * 静态数据按 TTL 过期;错误不缓存(下次取数重试)。
 */
class RouteDetailCache(
    private val clock: Clock,
    private val ttlMs: Long = 60_000,
) {
    private data class Entry(val detail: RouteDetail, val fetchedAtMs: Long)

    private val byBackend = ConcurrentHashMap<String, ConcurrentHashMap<String, Entry>>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    suspend fun getOrFetch(backend: TransitBackend, routeId: RouteId): TransitOutcome<RouteDetail> {
        val scope = byBackend.computeIfAbsent(backend.manifest.id.raw) { ConcurrentHashMap() }
        val lock = locks.computeIfAbsent("${backend.manifest.id.raw}\u0000${routeId.raw}") { Mutex() }
        // 单飞:同一 backend+route 的并发请求只发一次,后到者命中缓存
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
        if (routeId == null) {
            byBackend.remove(backendId.raw)
        } else {
            byBackend[backendId.raw]?.remove(routeId.raw)
        }
    }

    /** 全部后端配置/启停变化后清空(线路静态数据可能随后端切换而变)。 */
    fun clear() {
        byBackend.clear()
    }
}
