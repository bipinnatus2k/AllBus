package io.allbus.core.testing

import io.allbus.core.backend.AbstractBackend
import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.CityDirectoryProvider
import io.allbus.core.backend.CoverageReporter
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.Scope
import io.allbus.core.backend.StopArrivalsStreaming
import io.allbus.core.model.Capability
import io.allbus.core.model.CityInfo
import io.allbus.core.model.DirectionId
import io.allbus.core.model.FareQuery
import io.allbus.core.model.FareQuote
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Notice
import io.allbus.core.model.Page
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopArrivalsQuery
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emitAll

/** 测试 manifest 构造器。 */
fun fakeManifest(
    id: String = "fake.backend",
    capabilities: Set<Capability>,
    protocol: String = Negotiation.HOST_PROTOCOL,
    engine: EngineKind = EngineKind.NATIVE,
    scope: Scope = Scope(),
    cityParam: String? = null,
): BackendManifest = BackendManifest(
    id = BackendId(id),
    name = "测试后端",
    version = "1.0.0",
    protocol = protocol,
    engine = engine,
    capabilities = capabilities,
    scope = scope,
    cityParam = cityParam,
)

/**
 * 可编程假后端:未设置 handler 的能力走 AbstractBackend 的 Unsupported 兜底;
 * 各调用计数供断言。快照全离线,JVM 测试零网络。
 */
class FakeBackend(manifest: BackendManifest) : AbstractBackend(manifest), CoverageReporter, CityDirectoryProvider {
    var catalogCalls = 0
    var detailCalls = 0
    var realtimeCalls = 0
    var arrivalsCalls = 0
    var stopSearchCalls = 0
    var nearbyCalls = 0
    var noticesCalls = 0
    var cityDirectoryCalls = 0
    var stationDetailCalls = 0
    var fareQuoteCalls = 0

    /** 覆盖元数据:null = 不实现(按无覆盖信息处理)。可直接赋值以驱动路由测试。 */
    var coverageHandler: BackendCoverage? = null

    override fun coverage(): BackendCoverage? = coverageHandler

    /** 城市目录:默认 Unsupported(等价于未声明能力);声明了能力才有意义。 */
    var cityDirectoryHandler: suspend () -> TransitOutcome<List<CityInfo>> = {
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.CITY_DIRECTORY))
    }

    override suspend fun cityDirectory(): TransitOutcome<List<CityInfo>> =
        cityDirectoryHandler().also { cityDirectoryCalls++ }

    var catalogHandler: (String?) -> TransitOutcome<List<RouteSummary>> = {
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.ROUTE_CATALOG))
    }
    var detailHandler: (RouteId) -> TransitOutcome<RouteDetail> = {
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.ROUTE_DETAIL))
    }
    var realtimeHandler: (RouteId, DirectionId) -> TransitOutcome<RouteRealtime> = { _, _ ->
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.ROUTE_REALTIME))
    }
    var arrivalsHandler: (StopId, RouteId?, Int?) -> TransitOutcome<StopArrivals> = { _, _, _ ->
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.STOP_ARRIVALS))
    }
    var stopSearchHandler: (String) -> TransitOutcome<List<StopSummary>> = {
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.STOP_SEARCH))
    }
    var nearbyHandler: (GeoPoint, Int?) -> TransitOutcome<List<StopSummary>> = { _, _ ->
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.STOP_NEARBY))
    }
    var noticesHandler: (Int, Int) -> TransitOutcome<Page<Notice>> = { _, _ ->
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.NOTICES))
    }
    var stationDetailHandler: (StopId) -> TransitOutcome<StationInfo> = {
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.STATION_DETAIL))
    }
    var fareQuoteHandler: (FareQuery) -> TransitOutcome<FareQuote> = {
        TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.FARE_QUOTE))
    }

    override suspend fun routeCatalog(query: String?): TransitOutcome<List<RouteSummary>> =
        catalogHandler(query).also { catalogCalls++ }

    override suspend fun routeDetail(routeId: RouteId): TransitOutcome<RouteDetail> =
        detailHandler(routeId).also { detailCalls++ }

    override suspend fun routeRealtime(routeId: RouteId, directionId: DirectionId): TransitOutcome<RouteRealtime> =
        realtimeHandler(routeId, directionId).also { realtimeCalls++ }

    override suspend fun stopArrivals(stopId: StopId, routeId: RouteId?, limit: Int?): TransitOutcome<StopArrivals> =
        arrivalsHandler(stopId, routeId, limit).also { arrivalsCalls++ }

    override suspend fun stopSearch(query: String): TransitOutcome<List<StopSummary>> =
        stopSearchHandler(query).also { stopSearchCalls++ }

    override suspend fun stopNearby(center: GeoPoint, limit: Int?): TransitOutcome<List<StopSummary>> =
        nearbyHandler(center, limit).also { nearbyCalls++ }

    override suspend fun notices(cursor: Int, pageSize: Int): TransitOutcome<Page<Notice>> =
        noticesHandler(cursor, pageSize).also { noticesCalls++ }

    override suspend fun stationDetail(stopId: StopId): TransitOutcome<StationInfo> =
        stationDetailHandler(stopId).also { stationDetailCalls++ }

    override suspend fun fareQuote(query: FareQuery): TransitOutcome<FareQuote> =
        fareQuoteHandler(query).also { fareQuoteCalls++ }
}

/**
 * 推送型假后端:实现 StopArrivalsStreaming,用于验证 Orchestrator 的推拉分支。
 * 测试经 [emitArrivals] 注入快照或错误。
 */
class FakeStreamingArrivalsBackend(manifest: BackendManifest) : AbstractBackend(manifest), StopArrivalsStreaming {
    private val flow = MutableSharedFlow<TransitOutcome<StopArrivals>>(extraBufferCapacity = 1, replay = 0)
    var pollFallbackCalls = 0
    var observations = 0

    fun emitArrivals(outcome: TransitOutcome<StopArrivals>) {
        flow.tryEmit(outcome)
    }

    override fun observeStopArrivals(query: StopArrivalsQuery): Flow<TransitOutcome<StopArrivals>> =
        kotlinx.coroutines.flow.flow {
            observations++
            emitAll(flow.asSharedFlow())
        }

    override suspend fun stopArrivals(stopId: StopId, routeId: RouteId?, limit: Int?): TransitOutcome<StopArrivals> {
        pollFallbackCalls++
        return TransitOutcome.Err(io.allbus.core.model.TransitError.Unsupported(Capability.STOP_ARRIVALS))
    }
}

/** 快速构造 RouteSummary/StopSummary 的小工具。 */
fun routeSummary(id: String, name: String): RouteSummary = RouteSummary(RouteId(id), name)

fun stopSummary(id: String, name: String): StopSummary = StopSummary(StopId(id), name)
