package io.allbus.core.backend

import io.allbus.core.model.Capability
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
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.flow.Flow

/**
 * 后端接缝(端口)。适配器:JS 插件(PluginBackend)、原生内置后端、测试 FakeBackend。
 * 契约:一次调用 = 一次快照取数;无定时器(时间属于宿主轮询引擎);协程取消必须传播;
 * 全部返回 [TransitOutcome],错误是值不是异常(docs/architecture.md §4)。
 */
interface TransitBackend {
    val manifest: BackendManifest

    /** 线路目录;query=null = 全量目录,否则按名称过滤。 */
    suspend fun routeCatalog(query: String?): TransitOutcome<List<RouteSummary>>

    /** 线路详情:一次返回全部方向 + 各方向有序站点(方向归一化不变量)。 */
    suspend fun routeDetail(routeId: RouteId): TransitOutcome<RouteDetail>

    /** 某方向的实时车辆分布。 */
    suspend fun routeRealtime(routeId: RouteId, directionId: DirectionId): TransitOutcome<RouteRealtime>

    /** 按站到站;routeId=null = 该站全部线路。 */
    suspend fun stopArrivals(stopId: StopId, routeId: RouteId? = null, limit: Int? = null): TransitOutcome<StopArrivals>

    /** 站点搜索。 */
    suspend fun stopSearch(query: String): TransitOutcome<List<StopSummary>>

    /** 就近站点:返回 [center] 附近站点摘要(按距离升序),limit=null 由后端自定;无坐标站点剔除。 */
    suspend fun stopNearby(center: GeoPoint, limit: Int?): TransitOutcome<List<StopSummary>>

    /** 公告;cursor 为页游标,返回 nextCursor=null 表示末页。 */
    suspend fun notices(cursor: Int, pageSize: Int): TransitOutcome<Page<Notice>>

    /** 站点层级/站台/站内路径;后端未声明 [Capability.STATION_DETAIL] 时走 Unsupported 兜底。 */
    suspend fun stationDetail(stopId: StopId): TransitOutcome<StationInfo> =
        TransitOutcome.Err(TransitError.Unsupported(Capability.STATION_DETAIL))

    /** 起终点票价试算;后端未声明 [Capability.FARE_QUOTE] 时走 Unsupported 兜底。 */
    suspend fun fareQuote(query: FareQuery): TransitOutcome<FareQuote> =
        TransitOutcome.Err(TransitError.Unsupported(Capability.FARE_QUOTE))
}

/**
 * 默认全部返回 Unsupported。fake/插件包装/原生后端只覆写 manifest 已声明的能力;
 * 「说谎的 manifest」是唯一能触达默认实现的方式,构成 Unsupported 兜底(docs/architecture.md §4)。
 */
abstract class AbstractBackend(final override val manifest: BackendManifest) : TransitBackend {
    override suspend fun routeCatalog(query: String?): TransitOutcome<List<RouteSummary>> =
        unsupported(Capability.ROUTE_CATALOG)

    override suspend fun routeDetail(routeId: RouteId): TransitOutcome<RouteDetail> =
        unsupported(Capability.ROUTE_DETAIL)

    override suspend fun routeRealtime(routeId: RouteId, directionId: DirectionId): TransitOutcome<RouteRealtime> =
        unsupported(Capability.ROUTE_REALTIME)

    override suspend fun stopArrivals(stopId: StopId, routeId: RouteId?, limit: Int?): TransitOutcome<StopArrivals> =
        unsupported(Capability.STOP_ARRIVALS)

    override suspend fun stopSearch(query: String): TransitOutcome<List<StopSummary>> =
        unsupported(Capability.STOP_SEARCH)

    override suspend fun stopNearby(center: GeoPoint, limit: Int?): TransitOutcome<List<StopSummary>> =
        unsupported(Capability.STOP_NEARBY)

    override suspend fun notices(cursor: Int, pageSize: Int): TransitOutcome<Page<Notice>> =
        unsupported(Capability.NOTICES)

    override suspend fun stationDetail(stopId: StopId): TransitOutcome<StationInfo> =
        unsupported(Capability.STATION_DETAIL)

    override suspend fun fareQuote(query: FareQuery): TransitOutcome<FareQuote> =
        unsupported(Capability.FARE_QUOTE)

    private fun unsupported(cap: Capability): TransitOutcome<Nothing> =
        TransitOutcome.Err(TransitError.Unsupported(cap))
}
