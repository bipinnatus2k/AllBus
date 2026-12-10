package io.allbus.core.testing

import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.TransitBackend
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import java.time.Clock

/**
 * 组装一个直接挂 [FakeBackend]/[TransitBackend] 的 [TransitClient]:
 * 之前这段构建器在 6 个 feature Spec 里逐字复制(Home/RouteDetail/Search/Notices/Station/Settings)。
 * [clock] 传测试自己的 Clock 以驱动虚拟时间(与 assertUntil/clock.advance 同源)。
 */
fun testClient(
    vararg backends: TransitBackend,
    selector: BackendSelector = BackendSelector { null },
    clock: Clock = Clock.systemUTC(),
): TransitClient {
    val poller = PollEngine(clock)
    val cache = RouteDetailCache(clock)
    val orchestrator = RealtimeOrchestrator(CapabilityResolver(cache), poller, clock)
    return TransitClient(
        registry = BackendRegistry(backends.toList()),
        orchestrator = orchestrator,
        detailCache = cache,
        poller = poller,
        selector = selector,
        clock = clock,
    )
}
