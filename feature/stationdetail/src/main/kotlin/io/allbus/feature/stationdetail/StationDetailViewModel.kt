package io.allbus.feature.stationdetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.SiteId
import io.allbus.core.data.StopRef
import io.allbus.core.data.TransitClient
import io.allbus.core.data.stopFavoriteKey
import io.allbus.core.data.toResolution
import io.allbus.core.designsystem.semantic.scopedNotices
import io.allbus.core.model.Capability
import io.allbus.core.model.Notice
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StationDetailUiState(
    val arrivals: Realtime<StopArrivals> = Realtime.Loading,
    val favorite: Boolean = false,
    /** 命中当前站点/线路的场景化公告(全局公告留在公告屏)。 */
    val scopedNotices: List<Notice> = emptyList(),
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
    private val site: SiteId? = null,
) : ViewModel() {

    /** 收藏线路参照(可为 null);界面/WidgetPinner 使用的原始字符串。 */
    val routeId: String? = routeId?.raw
    private val routeIdValue: RouteId? = routeId

    /** 收藏状态流(工单 14:不再一次性读;toggle 后自动更新)。 */
    private val favorite = favorites.isFavoriteFlow(stopFavoriteKey(stopId, site))

    private val notices = MutableStateFlow<List<Notice>>(emptyList())

    // 不要把「每秒时钟」并进 UI state —— 那会让整屏到站列表每秒重组;
    // 「N 秒前更新」由 UpdatedCaption 叶子自己 tick。
    val state: StateFlow<StationDetailUiState> = kotlinx.coroutines.flow.combine(
        // 带 site 时走显式引用(直达该后端/城市);否则主站点
        site?.let { transit.observeStopArrivals(StopRef(it, stopId), routeId = routeIdValue) }
            ?: transit.observeStopArrivals(stopId, routeId = routeIdValue),
        favorite,
        notices,
    ) { arrivals, fav, allNotices ->
        StationDetailUiState(
            arrivals = arrivals,
            favorite = fav,
            scopedNotices = scopedNotices(
                allNotices,
                routeId = routeIdValue,
                stopId = stopId,
            ),
        )
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StationDetailUiState())

    init {
        loadNotices()
    }

    /**
     * 场景化公告:独立协程加载,失败静默(不阻塞到站;无作用域公告时横幅整块隐藏)。
     * 站点页无方向/行程上下文,按 stop/route(及其它未限定维度)过滤。
     */
    private fun loadNotices() {
        viewModelScope.launch {
            if (!transit.supports(Capability.NOTICE_SCOPES)) return@launch
            when (val outcome = transit.notices(cursor = 0, pageSize = 50)) {
                is TransitOutcome.Ok -> notices.value = outcome.value.items
                is TransitOutcome.Err -> Unit
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            // 工单 03:调用方不再拼 PollKey,站点解算在数据层
            transit.refreshStopArrivals(site.toResolution(), stopId, routeIdValue)
        }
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
