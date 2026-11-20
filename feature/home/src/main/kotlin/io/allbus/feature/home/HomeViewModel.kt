package io.allbus.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.RouteRowRef
import io.allbus.core.data.StopRowRef
import io.allbus.core.data.TransitClient
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.data.favoriteRowKey
import io.allbus.core.data.historyRowKey
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.dataOrNull
import io.allbus.core.model.distanceMetersTo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val NEARBY_CANDIDATE_CAP = 8
private const val NEARBY_ROUTES_PER_CARD = 2

enum class NearbyMode { LOCATION, FALLBACK }

/** 附近站点卡片:每站一卡,≤2 条有实时更新的线路。 */
data class NearbyStop(
    val stopId: StopId,
    val name: String,
    val position: GeoPoint? = null,
    val distanceMeters: Double? = null,
    val routeCount: Int = 0,
    val routes: List<RouteArrivals> = emptyList(),
    val loading: Boolean = true,
)

/** 主页预览状态:每个面板固定取 [HOME_PREVIEW_LIMIT] 条,全量由详情页分页承担。 */
data class HomeUiState(
    val history: List<HistoryEntry> = emptyList(),
    val favorites: List<FavoriteEntry> = emptyList(),
    val nearby: List<NearbyStop> = emptyList(),
    val nearbyMode: NearbyMode = NearbyMode.FALLBACK,
)

private data class NearbyPanel(val mode: NearbyMode, val stops: List<NearbyStop>)

/**
 * 主页(面板预览):浏览历史/收藏/附近。行数据与三张详情页共用 [TransitRowRepository],
 * 主页与详情渲染同一个 ListItem → 同行同 key 的 sharedBounds 过渡。
 * 附近候选 = 后端 stop_nearby(定位点、距离升序、限量),卡片实时经 observeStopArrivals 行级收集。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val transit: TransitClient,
    history: HistoryRepository,
    favorites: FavoriteRepository,
    private val location: LocationProvider,
    private val rows: TransitRowRepository,
) : ViewModel() {

    private val referencePoint = MutableStateFlow<GeoPoint?>(null)

    private val historyFlow = history.recentBrowsed(HOME_PREVIEW_LIMIT)
    private val favoritesFlow = favorites.favorites(HOME_PREVIEW_LIMIT)

    /** 就近站点候选 = 后端 stop_nearby(定位点、限量,距离升序);未定位/后端不支持 → 空候选回退提示。 */
    private val nearbyPanel: Flow<NearbyPanel> = referencePoint.flatMapLatest { origin ->
        val mode = if (origin != null) NearbyMode.LOCATION else NearbyMode.FALLBACK
        if (origin == null) {
            flowOf(NearbyPanel(mode, emptyList()))
        } else {
            flow { emit(transit.stopNearby(origin, NEARBY_CANDIDATE_CAP)) }.flatMapLatest { outcome ->
                val candidates = outcome.getOrNull().orEmpty()
                if (candidates.isEmpty()) {
                    flowOf(NearbyPanel(mode, emptyList()))
                } else {
                    combine(
                        candidates.map { summary ->
                            transit.observeStopArrivals(summary.id).map { it.toNearbyStop(summary, origin) }
                        },
                    ) { stops -> NearbyPanel(mode, stops.toList()) }
                }
            }
        }
    }

    val state: StateFlow<HomeUiState> = combine(
        historyFlow,
        favoritesFlow,
        nearbyPanel,
    ) { hist, favs, nearby ->
        HomeUiState(
            history = hist,
            favorites = favs,
            nearby = nearby.stops,
            nearbyMode = nearby.mode,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        refreshLocation()
    }

    /** 授权回调/RESUME 时重取最后已知位置;未授权时平台实现返回 null → 回退排序。 */
    fun refreshLocation() {
        viewModelScope.launch { referencePoint.value = location.lastKnownLocation() }
    }

    /** 历史行数据:线路使用退出详情时记录的参照站/方向;站点行直接观察站点到站。 */
    fun observeHistoryRow(entry: HistoryEntry): Flow<HomeRow>? {
        val refId = entry.refId ?: return null
        val key = historyRowKey(entry.kind, refId)
        return when (entry.kind) {
            HistoryKind.ROUTE -> rows.routeRow(
                RouteRowRef(
                    key = key,
                    routeId = RouteId(refId),
                    routeName = entry.name,
                    refStopId = entry.refStopId,
                    refDirectionId = entry.refDirectionId,
                ),
            ).map { HomeRow.Route(it) }

            HistoryKind.STOP -> rows.stopRow(StopRowRef(key, StopId(refId), entry.name))
                .map { HomeRow.Stop(it) }

            HistoryKind.QUERY -> null
        }
    }

    /** 收藏行数据:线路使用收藏时记录的参照站/方向;站点行直接观察站点到站。 */
    fun observeFavoriteRow(entry: FavoriteEntry): Flow<HomeRow> {
        val key = favoriteRowKey(entry.type, entry.refId)
        return when (entry.type) {
            FavoriteKind.ROUTE -> rows.routeRow(
                RouteRowRef(
                    key = key,
                    routeId = RouteId(entry.refId),
                    routeName = entry.name,
                    refStopId = entry.refStopId,
                    refDirectionId = entry.refDirectionId,
                ),
            ).map { HomeRow.Route(it) }

            FavoriteKind.STOP -> rows.stopRow(StopRowRef(key, StopId(entry.refId), entry.name))
                .map { HomeRow.Stop(it) }
        }
    }

    private fun Realtime<StopArrivals>.toNearbyStop(candidate: StopSummary, origin: GeoPoint): NearbyStop = NearbyStop(
        stopId = candidate.id,
        name = candidate.name,
        position = candidate.position,
        distanceMeters = candidate.position?.let { origin.distanceMetersTo(it) },
        routeCount = candidate.routeIds.size,
        routes = dataOrNull?.routes?.filter { it.arrivals.isNotEmpty() }?.take(NEARBY_ROUTES_PER_CARD).orEmpty(),
        loading = this is Realtime.Loading,
    )
}
