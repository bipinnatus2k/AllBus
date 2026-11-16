package io.allbus.core.backend

import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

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

    suspend fun getOrFetch(backend: TransitBackend, routeId: RouteId): TransitOutcome<RouteDetail> {
        val scope = byBackend.getOrPut(backend.manifest.id.raw) { ConcurrentHashMap() }
        val now = clock.millis()
        scope[routeId.raw]?.let { entry ->
            if (now - entry.fetchedAtMs < ttlMs) return TransitOutcome.Ok(entry.detail)
        }
        return when (val fetched = backend.routeDetail(routeId)) {
            is TransitOutcome.Ok -> {
                scope[routeId.raw] = Entry(fetched.value, now)
                fetched
            }
            is TransitOutcome.Err -> fetched
        }
    }

    fun invalidate(backendId: BackendId, routeId: RouteId? = null) {
        if (routeId == null) byBackend.remove(backendId.raw)
        else byBackend[backendId.raw]?.remove(routeId.raw)
    }
}
