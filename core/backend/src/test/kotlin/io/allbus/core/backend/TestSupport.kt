package io.allbus.core.backend

import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** 可手动推进的假时钟(虚拟时间用于 TTL/过期场景)。 */
class MutableClock(var nowMs: Long = 1_700_000_000_000) : Clock() {
    override fun getZone(): ZoneId = ZoneId.of("UTC")
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = Instant.ofEpochMilli(nowMs)
    fun advance(ms: Long) {
        nowMs += ms
    }
}

/** 测试用后端桩:只覆写需要的能力,其余走 AbstractBackend 的 Unsupported 兜底。 */
class TestBackend(
    manifest: BackendManifest,
    private val detail: RouteDetail? = null,
    private val realtime: (RouteId, DirectionId) -> TransitOutcome<RouteRealtime> =
        { _, _ -> TransitOutcome.Err(TransitError.Unsupported(Capability.ROUTE_REALTIME)) },
    private val arrivals: (StopId, RouteId?, Int?) -> TransitOutcome<StopArrivals> =
        { _, _, _ -> TransitOutcome.Err(TransitError.Unsupported(Capability.STOP_ARRIVALS)) },
) : AbstractBackend(manifest) {
    var detailCalls = 0

    override suspend fun routeDetail(routeId: RouteId): TransitOutcome<RouteDetail> {
        detailCalls++
        val d = detail ?: return TransitOutcome.Err(TransitError.Parse("no detail fixture"))
        return TransitOutcome.Ok(d)
    }

    override suspend fun routeRealtime(routeId: RouteId, directionId: DirectionId): TransitOutcome<RouteRealtime> =
        realtime(routeId, directionId)

    override suspend fun stopArrivals(stopId: StopId, routeId: RouteId?, limit: Int?): TransitOutcome<StopArrivals> =
        arrivals(stopId, routeId, limit)
}

/** 测试 manifest 构造器。 */
fun manifestOf(
    id: String = "test.backend",
    capabilities: Set<Capability>,
    protocol: String = Negotiation.HOST_PROTOCOL,
    engine: EngineKind = EngineKind.NATIVE,
): BackendManifest = BackendManifest(
    id = BackendId(id),
    name = "测试后端",
    version = "1.0.0",
    protocol = protocol,
    engine = engine,
    capabilities = capabilities,
)

object TestJson {
    val json = Json { ignoreUnknownKeys = true }

    /** 从 :fixtures 资源加载 example-city JSON(类路径直读)。 */
    fun fixture(path: String): JsonObject {
        val text = javaClass.getResourceAsStream("/example-city/$path")
            ?.bufferedReader(Charsets.UTF_8)?.readText()
            ?: throw IllegalStateException("fixture 不存在: /example-city/$path")
        return json.parseToJsonElement(text).let { it as JsonObject }
    }
}
