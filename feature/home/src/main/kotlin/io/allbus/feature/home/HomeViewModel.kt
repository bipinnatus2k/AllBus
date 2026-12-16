package io.allbus.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.backend.BackendState
import io.allbus.core.data.CityDirectory
import io.allbus.core.data.CityDirectoryRepository
import io.allbus.core.data.Fanout
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.SiteId
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.data.StopHit
import io.allbus.core.data.StopRowRef
import io.allbus.core.data.StopRowState
import io.allbus.core.data.TransitClient
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.data.nearbyStopRowKey
import io.allbus.core.data.stopNearbyFanout
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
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
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val NEARBY_CANDIDATE_CAP = 8

/** 附近扇出结果缓存 TTL(工单 06:按定位点+参与后端,60 秒)。 */
private const val NEARBY_CACHE_TTL_MS = 60_000L

enum class NearbyMode { LOCATION, FALLBACK }

/** 附近站点卡片:每站一卡(与附近详情页同款渲染,完整线路行由 stopRow 提供)。 */
data class NearbyStop(
    val stopId: StopId,
    val name: String,
    val position: GeoPoint? = null,
    val distanceMeters: Double? = null,
    val routeCount: Int = 0,
    val routes: List<StopArrivalRow> = emptyList(),
    val loading: Boolean = true,
    /** 来源站点(docs multi-backend.md §9.1):跳详情/观察实时都要用它定位后端与城市。 */
    val site: SiteId? = null,
)

/** 主页预览状态:每个面板固定取 [HOME_PREVIEW_LIMIT] 条,全量由详情页分页承担。 */
data class HomeUiState(
    val history: List<HistoryEntry> = emptyList(),
    val favorites: List<FavoriteEntry> = emptyList(),
    val nearby: List<NearbyStop> = emptyList(),
    val nearbyMode: NearbyMode = NearbyMode.FALLBACK,
    /** 头部定位文案行的城市展示名;null = 未解析到(UI 用「当前位置」占位)。 */
    val locationLabel: String? = null,
) {
    /** 出行面板只展示关注线路(站点关注在关注详情页管理)。 */
    val favoriteRoutes: List<FavoriteEntry>
        get() = favorites.filter { it.type == FavoriteKind.ROUTE }

    val favoriteRouteCount: Int get() = favoriteRoutes.size

    val isFavoritesEmpty: Boolean get() = favoriteRoutes.isEmpty()
}

private data class NearbyPanel(val mode: NearbyMode, val stops: List<NearbyStop>)

/**
 * 主页(面板预览):浏览历史/收藏/附近。行数据与三张详情页共用 [TransitRowRepository]
 * (静态流 + 实时流拆分,首帧由条目静态信息打底);附近卡片与详情页同走 stopRow 行池。
 * 每次状态发射记录进 [HomePanelPreview],作为详情页过渡首帧种子。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val transit: TransitClient,
    history: HistoryRepository,
    favorites: FavoriteRepository,
    private val location: LocationProvider,
    private val rows: TransitRowRepository,
    private val preview: HomePanelPreview,
    private val cityDirectories: CityDirectoryRepository? = null,
) : ViewModel() {

    private val referencePoint = MutableStateFlow<GeoPoint?>(null)
    private val locationLabel = MutableStateFlow<String?>(null)

    private val historyFlow = history.recentBrowsed(HOME_PREVIEW_LIMIT)
    private val favoritesFlow = favorites.favorites(HOME_PREVIEW_LIMIT)

    /**
     * 就近站点候选(工单 06):范围筛选(覆盖含定位点 + 最近城市;无覆盖默认不查)
     * + 2km 距离过滤(docs/multi-backend.md §8 修改处),按距离全局归并后截断。
     * 结果按「定位点 + 参与的后端」缓存 60 秒:定位不动时翻页/重进主页不再重算。
     * 未定位 → 空候选回退提示;单路失败不影响其它路,全失败才空候选。
     */
    private val nearbyPanel: Flow<NearbyPanel> = referencePoint.flatMapLatest { origin ->
        val mode = if (origin != null) NearbyMode.LOCATION else NearbyMode.FALLBACK
        if (origin == null) {
            flowOf(NearbyPanel(mode, emptyList()))
        } else {
            flow { emit(cachedNearbyFanout(origin)) }.flatMapLatest { fanout ->
                val candidates = fanout.items
                if (candidates.isEmpty()) {
                    flowOf(NearbyPanel(mode, emptyList()))
                } else {
                    combine(
                        candidates.map { hit ->
                            // 行 key 与池键都带 site:两城的同名站必须分开(docs §9.2/§10.2)
                            rows.stopRow(
                                StopRowRef(
                                    key = nearbyStopRowKey(hit.summary.id, hit.site),
                                    stopId = hit.summary.id,
                                    stopName = hit.summary.name,
                                    site = hit.site,
                                ),
                            ).map { it.toNearbyStop(hit, origin) }
                        },
                    ) { stops -> NearbyPanel(mode, stops.toList()) }
                }
            }
        }
    }

    /** 扇出结果的 60 秒 TTL 缓存(key = 定位点 + 请求参数;命中即免网络)。
     * 时间取 wall-clock(缓存淘汰语义,不影响调度正确性——stale 只会多算一次网络,不会串数据)。 */
    private class NearbyCache(val center: GeoPoint, val atMs: Long, val fanout: Fanout<StopHit>)

    @Volatile
    private var nearbyCache: NearbyCache? = null

    private suspend fun cachedNearbyFanout(origin: GeoPoint): Fanout<StopHit> {
        val now = System.currentTimeMillis()
        val cached = nearbyCache
        if (cached != null && cached.center == origin && now - cached.atMs < NEARBY_CACHE_TTL_MS) {
            return cached.fanout
        }
        val fanout = transit.stopNearbyFanout(origin, NEARBY_CANDIDATE_CAP)
        nearbyCache = NearbyCache(origin, now, fanout)
        return fanout
    }

    val state: StateFlow<HomeUiState> = combine(
        historyFlow,
        favoritesFlow,
        nearbyPanel,
        locationLabel,
    ) { hist, favs, nearby, label ->
        HomeUiState(
            history = hist,
            favorites = favs,
            nearby = nearby.stops,
            nearbyMode = nearby.mode,
            locationLabel = label,
        )
    }
        // 详情页过渡种子:分页未就绪前先渲染主页同源条目,就绪后按 key 插值/删除
        .onEach(preview::record)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        refreshLocation()
    }

    /** 授权回调/RESUME 时重取最后已知位置;未授权时平台实现返回 null → 回退排序。 */
    fun refreshLocation() {
        viewModelScope.launch {
            referencePoint.value = location.lastKnownLocation()
            locationLabel.value = resolveLocationLabel()
        }
    }

    /**
     * 头部定位文案的城市展示名:复用主站点当前城市 + 城市目录(与设置页「地区」同源);
     * 目录不可用时回退后端自称的 scope.city / 覆盖城市名,拿不到真实地名时返回 null(UI 显示「当前位置」)。
     * 不写死「深圳」,也不做逆地理编码。
     */
    private suspend fun resolveLocationLabel(): String? = runCatching {
        val site = transit.primarySite()?.site ?: return@runCatching null
        val active = transit.backendStates()
            .filterIsInstance<BackendState.Active>()
            .firstOrNull { it.manifest.id == site.backendId }
        val cities = (cityDirectories?.directory(site.backendId) as? CityDirectory.Ready)?.cities.orEmpty()
        val city = site.cityId?.let { id -> cities.firstOrNull { it.id == id } } ?: cities.singleOrNull()
        city?.name?.takeIf { it.isNotBlank() }
            ?: active?.manifest?.scope?.city?.takeIf { it.isNotBlank() }
            ?: active?.coverage?.cityLabel?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** 历史行静态流(QUERY 无行):线路使用退出详情时记录的参照站/方向。 */
    fun observeHistoryRowStatic(entry: HistoryEntry): Flow<HomeRow>? = rows.historyRowStatic(entry)

    /** 历史行实时流(QUERY 无行):参照站到站 / 首条到站。 */
    fun observeHistoryRowRealtime(entry: HistoryEntry): Flow<RowRealtime>? = rows.historyRowRealtime(entry)

    /** 收藏行静态流:线路使用收藏时记录的参照站/方向。 */
    fun observeFavoriteRowStatic(entry: FavoriteEntry): Flow<HomeRow> = rows.favoriteRowStatic(entry)

    /** 收藏行实时流:参照站到站 / 首条到站。 */
    fun observeFavoriteRowRealtime(entry: FavoriteEntry): Flow<RowRealtime> = rows.favoriteRowRealtime(entry)

    private fun StopRowState.toNearbyStop(hit: StopHit, origin: GeoPoint): NearbyStop = NearbyStop(
        stopId = hit.summary.id,
        name = stopName,
        position = hit.summary.position,
        distanceMeters = hit.summary.position?.let { origin.distanceMetersTo(it) },
        routeCount = hit.summary.routeIds.size,
        routes = routes,
        loading = loading,
        site = hit.site,
    )
}
