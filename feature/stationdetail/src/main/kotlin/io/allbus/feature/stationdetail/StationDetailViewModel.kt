package io.allbus.feature.stationdetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.SiteId
import io.allbus.core.data.SiteResolution
import io.allbus.core.data.TransitClient
import io.allbus.core.data.launchScopedNotices
import io.allbus.core.data.persistedSite
import io.allbus.core.data.stopFavoriteKey
import io.allbus.core.designsystem.semantic.scopedNotices
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteId
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.dataOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StationDetailUiState(
    val arrivals: Realtime<StopArrivals> = Realtime.Loading,
    val favorite: Boolean = false,
    /** 站点层级/路径;null = 后端未提供/失败/加载中。到站数据不等待它。 */
    val station: StationInfo? = null,
    /** 命中当前站点/线路的场景化公告(全局公告留在公告屏)。 */
    val scopedNotices: List<Notice> = emptyList(),
    /** 本屏后端已声明能力(§19:到站增强区块只在声明后展示)。 */
    val caps: Set<Capability> = emptySet(),
    /** 本地按方向切换显示的当前方向;null = 未切换(显示全部到站)。 */
    val selectedDirectionId: DirectionId? = null,
)

private data class StationExtras(
    val station: StationInfo? = null,
    val notices: List<Notice> = emptyList(),
    val caps: Set<Capability> = emptySet(),
)

/**
 * 站点到站屏(推拉统一入口的第二个实时消费者)。
 *
 * [resolution] 指明该站属于哪个后端/城市(docs/multi-backend.md §7/§9.2);Primary = 主站点
 * (旧路由/旧深链的兼容路径)。取数统一走解算版重载;持久化身份走 [resolvedSite] 同步派生。
 */
class StationDetailViewModel(
    private val transit: TransitClient,
    private val favorites: FavoriteRepository,
    val stopId: StopId,
    routeId: RouteId?,
    val resolution: SiteResolution = SiteResolution.Primary,
) : ViewModel() {

    /** 持久化站点身份:同步投影走 [persistedSite](Site.kt 语义),无解算时序窗口。 */
    val resolvedSite: SiteId? = resolution.persistedSite

    /** 收藏线路参照(可为 null);界面/WidgetPinner 使用的原始字符串。 */
    val routeId: String? = routeId?.raw

    /** 进入时携带的线路上下文(方向换向/提醒目标解析用)。 */
    val routeIdRef: RouteId? = routeId

    private val favorite = favorites.isFavoriteFlow(stopFavoriteKey(stopId, resolvedSite))
    private val stationInfo = MutableStateFlow<StationInfo?>(null)
    private val notices = MutableStateFlow<List<Notice>>(emptyList())
    private val caps = MutableStateFlow<Set<Capability>>(emptySet())
    private val selectedDirection = MutableStateFlow<DirectionId?>(null)

    private val arrivalsFlow = transit.observeStopArrivals(resolution, stopId, routeId = routeIdRef)

    private val extras = combine(stationInfo, notices, caps) { station, scoped, declared ->
        StationExtras(station = station, notices = scoped, caps = declared)
    }

    init {
        viewModelScope.launch { stationInfo.value = loadStationDetail() }
        loadNotices()
        viewModelScope.launch { caps.value = transit.capabilities(resolution) }
    }

    private suspend fun loadStationDetail(): StationInfo? =
        when (val outcome = transit.stationDetail(resolution, stopId)) {
            is TransitOutcome.Ok -> outcome.value
            is TransitOutcome.Err -> null
        }

    // 不要把「每秒时钟」并进 UI state —— 那会让整屏到站列表每秒重组;
    // 「N 秒前更新」由 UpdatedCaption 叶子自己 tick。
    val state: StateFlow<StationDetailUiState> = combine(
        arrivalsFlow,
        favorite,
        extras,
        selectedDirection,
    ) { arrivals, fav, extra, direction ->
        StationDetailUiState(
            arrivals = arrivals,
            favorite = fav,
            station = extra.station,
            scopedNotices = scopedNotices(
                extra.notices,
                routeId = routeIdRef,
                stopId = stopId,
            ),
            caps = extra.caps,
            selectedDirectionId = direction,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StationDetailUiState())

    /** 场景化公告:独立协程加载,失败静默(不阻塞到站;无作用域公告时横幅整块隐藏)。 */
    private fun loadNotices() {
        viewModelScope.launchScopedNotices(transit, resolution) { notices.value = it }
    }

    /** 下拉刷新:触发一次立即轮询并重读能力(GTFS 派生能力在摄入 Ready 后才并入)。 */
    suspend fun refresh() {
        transit.refreshStopArrivals(resolution, stopId, routeIdRef)
        caps.value = transit.capabilities(resolution)
    }

    /**
     * 底栏「换向」:在可切换方向间本地循环切换显示(方向来自到站数据 RouteArrivals.directionId;
     * 仅一个方向或无方向时不变,按钮禁用)。
     */
    fun switchDirection() {
        val data = state.value.arrivals.dataOrNull ?: return
        val available = stationDirectionIds(data.routes, routeIdRef)
        val next = nextStationDirection(selectedDirection.value, available) ?: return
        selectedDirection.value = next
    }

    fun toggleFavorite() {
        val stop = state.value.arrivals.dataOrNull?.stop ?: return
        viewModelScope.launch { favorites.toggleStop(stop, site = resolvedSite) }
    }
}
