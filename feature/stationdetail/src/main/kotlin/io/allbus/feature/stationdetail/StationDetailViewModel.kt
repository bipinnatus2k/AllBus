package io.allbus.feature.stationdetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.SiteId
import io.allbus.core.data.StopRef
import io.allbus.core.data.TransitClient
import io.allbus.core.data.launchScopedNotices
import io.allbus.core.data.stopFavoriteKey
import io.allbus.core.data.toResolution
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
import kotlinx.coroutines.CancellationException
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

/**
 * 站点到站屏(推拉统一入口的第二个实时消费者)。
 *
 * [site] 指明该站属于哪个后端/城市(docs/multi-backend.md §7/§9.2);null = 主站点
 * (旧路由/旧深链的兼容路径,与 P1 之前行为一致)。
 */
class StationDetailViewModel(
    private val transit: TransitClient,
    private val favorites: FavoriteRepository,
    val stopId: StopId,
    routeId: RouteId?,
    val site: SiteId? = null,
) : ViewModel() {

    /** 收藏线路参照(可为 null);界面/WidgetPinner 使用的原始字符串。 */
    val routeId: String? = routeId?.raw

    /** 进入时携带的线路上下文(方向换向/提醒目标解析用)。 */
    val routeIdRef: RouteId? = routeId

    /** 收藏状态流(工单 14:不再一次性读;toggle 后自动更新)。 */
    private val favorite = favorites.isFavoriteFlow(stopFavoriteKey(stopId, site))

/** 站点层级:独立状态流,失败只让站内区块消失,不影响到站主列表。 */
    private val stationInfo = MutableStateFlow<StationInfo?>(null)

    /** 场景化公告:独立状态流,失败只让横幅消失。 */
    private val notices = MutableStateFlow<List<Notice>>(emptyList())

    /** 增强区块门控基线(§19):已声明能力集,初始空 = 全部隐藏;init 与每次 refresh 重读。 */
    private val caps = MutableStateFlow<Set<Capability>>(emptySet())

    /** 本地换向选中的方向;null = 未切换,按原列表显示全部方向。 */
    private val selectedDirection = MutableStateFlow<DirectionId?>(null)

    init {
        viewModelScope.launch {
            stationInfo.value = loadStationDetail()
        }
        loadNotices()
        viewModelScope.launch { caps.value = transit.capabilities(site) }
    }

    /** 非阻塞取数:显式 site 直达对应后端;失败/未声明能力 → null。 */
    private suspend fun loadStationDetail(): StationInfo? = runCatching {
        val outcome = site?.let { transit.stationDetail(it, stopId) } ?: transit.stationDetail(stopId)
        when (outcome) {
            is TransitOutcome.Ok -> outcome.value
            is TransitOutcome.Err -> null
        }
    }.getOrElse { e ->
        // 站内区块是增强信息:任何失败都只让区块消失,不影响到站主列表;
        // 协程取消必须继续传播(不能在 runCatching 里被吞掉)。
        if (e is CancellationException) throw e
        null
    }

    // 不要把「每秒时钟」并进 UI state —— 那会让整屏到站列表每秒重组;
    // 「N 秒前更新」由 UpdatedCaption 叶子自己 tick。
    val state: StateFlow<StationDetailUiState> = combine(
        // 带 site 时走显式引用(直达该后端/城市);否则主站点
        site?.let { transit.observeStopArrivals(StopRef(it, stopId), routeId = routeIdRef) }
            ?: transit.observeStopArrivals(stopId, routeId = routeIdRef),
        favorite,
        stationInfo,
        notices,
        caps,
    ) { arrivals, fav, station, allNotices, declared ->
        StationDetailUiState(
            arrivals = arrivals,
            favorite = fav,
            station = station,
            scopedNotices = scopedNotices(
                allNotices,
                routeId = routeIdRef,
                stopId = stopId,
            ),
            caps = declared,
        )
    }
        .combine(selectedDirection) { s, dir -> s.copy(selectedDirectionId = dir) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StationDetailUiState())

    /**
     * 场景化公告:独立协程加载,失败静默(不阻塞到站;无作用域公告时横幅整块隐藏)。
     * 站点页无方向/行程上下文,按 stop/route(及其它未限定维度)过滤。
     */
    private fun loadNotices() {
        viewModelScope.launchScopedNotices(transit, site) { notices.value = it }
    }
    fun refresh() {
        viewModelScope.launch {
            // 工单 03:调用方不再拼 PollKey,站点解算在数据层
            transit.refreshStopArrivals(site.toResolution(), stopId, routeIdRef)
            // GTFS 派生能力在摄入 Ready 后才并入 manifest,下拉刷新顺带重读(首启窗口补齐增强区块)
            caps.value = transit.capabilities(site)
        }
    }

    /**
     * 底栏「换向」:在可切换方向间本地循环切换显示(方向来自到站数据 RouteArrivals.directionId;
     * 仅一个方向或无方向时不变,按钮禁用)。
     */
    fun switchDirection() {
        val data = (state.value.arrivals as? Realtime.Ready)?.data ?: return
        val available = stationDirectionIds(data.routes, routeIdRef)
        val next = nextStationDirection(selectedDirection.value, available) ?: return
        selectedDirection.value = next
    }

    fun toggleFavorite() {
        viewModelScope.launch {
            // 需要 StopSummary 名称:从最近一次 Ready 数据取
            val stop = (state.value.arrivals as? Realtime.Ready)?.data?.stop
            val summary = stop ?: io.allbus.core.model.StopSummary(stopId, "")
            favorites.toggleStop(summary, site = site)
            // 收藏状态由 favorite 流自动跟随(existsFlow),不再手工回写
        }
    }
}
