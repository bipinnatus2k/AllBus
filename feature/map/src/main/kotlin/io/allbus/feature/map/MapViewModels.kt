package io.allbus.feature.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.SiteId
import io.allbus.core.data.SiteResolution
import io.allbus.core.data.TransitClient
import io.allbus.core.data.persistedSite
import io.allbus.core.data.stopNearbyFanout
import io.allbus.core.model.DirectionId
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.distanceMetersTo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 线路地图 UI 状态:详情(方向解析后)+ 实时 + 选中。 */
data class RouteMapUiState(
    val detail: TransitOutcome<RouteDetail>? = null,
    val directionId: DirectionId? = null,
    val direction: io.allbus.core.model.RouteDirection? = null,
    val realtime: Realtime<io.allbus.core.model.RouteRealtime> = Realtime.Loading,
    val selectedStopId: StopId? = null,
    val selectedVehicleId: String? = null,
)

/**
 * 线路地图取数:
 * - `TransitClient.route(RouteRef(site, routeId))` 取方向(按 directionId 匹配,找不到回落首方向);
 * - `TransitClient.observeRouteRealtime(RouteRef(site, routeId), directionId)` 取车辆实时;
 * - 点站点 marker 选中该站(`selectedStopId` 高亮),点车辆 marker 选中该车。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RouteMapViewModel(
    private val transit: TransitClient,
    val routeId: RouteId,
    directionId: DirectionId?,
    val resolution: SiteResolution = SiteResolution.Primary,
) : ViewModel() {

    /** 持久化站点身份:同步投影走 [persistedSite](Site.kt 语义),无解算时序窗口。 */
    val resolvedSite: SiteId? = resolution.persistedSite

    private val directionFlow = MutableStateFlow(directionId)
    private val detailFlow = MutableStateFlow<TransitOutcome<RouteDetail>?>(null)

    // 实时结果与所属方向成对下发:换向瞬间旧方向的 Ready 不会被配到新方向上。
    private val realtimeFlow: Flow<Pair<DirectionId?, Realtime<io.allbus.core.model.RouteRealtime>>> =
        combine(detailFlow, directionFlow) { outcome, dir ->
            (outcome as? TransitOutcome.Ok)?.value?.let { resolved ->
                resolveRouteMapDirection(resolved.directions, dir)?.id
            }
        }
            .flatMapLatest { resolvedId ->
                if (resolvedId == null) {
                    flowOf(null to Realtime.Loading)
                } else {
                    val source = transit.observeRouteRealtime(resolution, routeId, resolvedId)
                    source.map { resolvedId to it }.onStart { emit(resolvedId to Realtime.Loading) }
                }
            }
    private val selectedStop = MutableStateFlow<StopId?>(null)
    private val selectedVehicle = MutableStateFlow<String?>(null)

    val state = combine(
        detailFlow,
        directionFlow,
        realtimeFlow,
        selectedStop,
        selectedVehicle,
    ) { detail, dir, realtimePair, stop, vehicle ->
        val detailValue = (detail as? TransitOutcome.Ok)?.value
        val direction = detailValue?.let { resolved ->
            resolveRouteMapDirection(resolved.directions, dir)
        }
        val (realtimeDirection, realtime) = realtimePair
        RouteMapUiState(
            detail = detail,
            directionId = direction?.id,
            direction = direction,
            realtime = if (realtimeDirection == direction?.id) realtime else Realtime.Loading,
            selectedStopId = stop,
            selectedVehicleId = vehicle,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RouteMapUiState())

    init {
        reload()
    }

    fun reload() {
        viewModelScope.launch {
            detailFlow.value = transit.route(resolution, routeId)
        }
    }

    /** 底栏「换向」:在可用方向间切到另一方向,并清空旧方向下的站点/车辆选中。 */
    fun switchDirection() {
        val detail = (detailFlow.value as? TransitOutcome.Ok)?.value ?: return
        val current = resolveRouteMapDirection(detail.directions, directionFlow.value)?.id
        val next = detail.directions.firstOrNull { it.id != current } ?: return
        directionFlow.value = next.id
        selectedStop.value = null
        selectedVehicle.value = null
    }

    fun selectStop(stopId: StopId) {
        selectedStop.value = stopId
        selectedVehicle.value = null
    }

    fun selectVehicle(vehicleId: String) {
        selectedVehicle.value = vehicleId
    }

    /** marker 点击分派:`stop:<id>` 选中站、`vehicle:<id>` 选中车;其余忽略。 */
    fun onMarkerClick(markerId: String) {
        val (kind, raw) = parseMapMarkerId(markerId) ?: return
        when (kind) {
            "stop" -> selectStop(StopId(raw))
            "vehicle" -> selectVehicle(raw)
        }
    }
}

/**
 * 站点地图 UI 状态:到站与场景坐标(优先 stationDetail 的 station.position,其次 stop.position);
 * [selectedDirectionId] 为底栏「换向」本地循环后的当前方向,未切换时为 null。
 */
data class StationMapUiState(
    val arrivals: Realtime<StopArrivals> = Realtime.Loading,
    val scenePosition: GeoPoint? = null,
    val nearbyPositions: List<GeoPoint> = emptyList(),
    val selectedDirectionId: DirectionId? = null,
)

/**
 * 站点地图取数:
 * - `observeStopArrivals` 取站名与到站列表;
 * - `stationDetail` 尝试补坐标(`StationInfo.station.position`);失败/未声明时回落 `stop.position`;
 * - 场景由 `buildStationScene`(主站 + 附近站可选)构建;本轮附近站坐标无独立来源,场景只画主站。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StationMapViewModel(
    private val transit: TransitClient,
    val stopId: StopId,
    routeId: RouteId?,
    val resolution: SiteResolution = SiteResolution.Primary,
) : ViewModel() {

    /** 持久化站点身份:同步投影走 [persistedSite](Site.kt 语义),无解算时序窗口。 */
    val resolvedSite: SiteId? = resolution.persistedSite

    private val routeIdRef: RouteId? = routeId
    private val stationPosition = MutableStateFlow<GeoPoint?>(null)
    private val selectedDirection = MutableStateFlow<DirectionId?>(null)

    private val arrivalsFlow: Flow<Realtime<StopArrivals>> =
        transit.observeStopArrivals(resolution, stopId, routeIdRef)

    val state = combine(arrivalsFlow, stationPosition, selectedDirection) { arrivals, stationPos, direction ->
        val stopPos = (arrivals as? Realtime.Ready)?.data?.stop?.position
        StationMapUiState(
            arrivals = arrivals,
            scenePosition = stationPos ?: stopPos,
            nearbyPositions = emptyList(),
            selectedDirectionId = direction,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StationMapUiState())

    init {
        viewModelScope.launch {
            stationPosition.value = loadStationPosition()
        }
    }

    private suspend fun loadStationPosition(): GeoPoint? = runCatching {
        val outcome = transit.stationDetail(resolution, stopId)
        (outcome as? TransitOutcome.Ok)?.value?.station?.position
    }.getOrElse { e ->
        if (e is CancellationException) throw e
        null
    }

    /** 底栏「换向」:在到站数据可用方向间本地循环切换(无方向/仅一方向时不变)。 */
    fun switchDirection() {
        val routes = (state.value.arrivals as? Realtime.Ready)?.data?.routes ?: return
        val next = nextStationMapDirection(selectedDirection.value, stationMapDirectionIds(routes)) ?: return
        selectedDirection.value = next
    }

    /** 更多「刷新」:刷新到站轮询并重读站点坐标。 */
    fun refresh() {
        viewModelScope.launch {
            transit.refreshStopArrivals(resolution, stopId, routeIdRef)
            stationPosition.value = loadStationPosition()
        }
    }
}

/** 附近地图单站项(扇出命中映射后;无坐标站已过滤,不进 markers/卡片)。 */
data class NearbyMapStopItem(
    val stopId: StopId,
    val name: String,
    val position: GeoPoint?,
    val distanceMeters: Double?,
    val routeNames: List<String>,
)

/** 附近地图 UI 状态:用户位置 + 站点项 + 选中;`showEmpty` 驱动空态。 */
data class NearbyMapUiState(
    val userPosition: GeoPoint? = null,
    val stops: List<NearbyMapStopItem> = emptyList(),
    val selectedStopId: StopId? = null,
    val loading: Boolean = true,
) {
    val selected: NearbyMapStopItem? get() = stops.firstOrNull { it.stopId == selectedStopId && it.position != null }

    val showEmpty: Boolean get() = !loading && (userPosition == null || stops.all { it.position == null })
}

/**
 * 附近地图取数:
 * - `LocationProvider.lastKnownLocation()` + `TransitClient.stopNearbyFanout(origin)` 的 `items`
 *   (`StopHit.summary.position` / site);
 * - 无定位 → 空态;场景由 `buildNearbyScene` 构建,无坐标站跳过 marker;
 * - 点 marker 选中站点,底部卡提供外部导航(`geo:` / 高德降级见 [geoNavigationUri])。
 */
class NearbyMapViewModel(
    private val transit: TransitClient,
    private val location: LocationProvider,
) : ViewModel() {

    private val inner = MutableStateFlow(NearbyMapUiState())

    val state = inner

    init {
        reload()
    }

    fun reload() {
        viewModelScope.launch {
            inner.value = NearbyMapUiState(loading = true)
            val origin = try {
                location.lastKnownLocation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (origin == null) {
                inner.value = NearbyMapUiState(userPosition = null, stops = emptyList(), loading = false)
                return@launch
            }
            val fanout = try {
                transit.stopNearbyFanout(origin)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val stops = fanout?.items.orEmpty().map { hit ->
                val position = hit.summary.position
                NearbyMapStopItem(
                    stopId = hit.summary.id,
                    name = hit.summary.name,
                    position = position,
                    distanceMeters = position?.let { origin.distanceMetersTo(it) },
                    routeNames = hit.summary.routeIds.map { it.raw }.filter { it.isNotBlank() }.distinct(),
                )
            }
            val selected = inner.value.selectedStopId?.takeIf { sel -> stops.any { it.stopId == sel && it.position != null } }
                ?: stops.firstOrNull { it.position != null }?.stopId
            inner.value = NearbyMapUiState(
                userPosition = origin,
                stops = stops,
                selectedStopId = selected,
                loading = false,
            )
        }
    }

    fun onMarkerClick(markerId: String) {
        val (kind, raw) = parseMapMarkerId(markerId) ?: return
        if (kind == "stop") selectStop(StopId(raw))
    }

    fun selectStop(stopId: StopId) {
        val current = inner.value
        if (current.stops.any { it.stopId == stopId && it.position != null }) {
            inner.value = current.copy(selectedStopId = stopId)
        }
    }
}
