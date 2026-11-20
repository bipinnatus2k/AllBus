package io.allbus.feature.routedetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.PollKey
import io.allbus.core.data.TransitClient
import io.allbus.core.data.routeFavoriteKey
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitOutcome
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RouteDetailUiState(
    val detail: TransitOutcome<RouteDetail>? = null,
    val directionId: DirectionId? = null,
    val realtime: Realtime<RouteRealtime> = Realtime.Loading,
    val favorite: Boolean = false,
    val nowMs: Long = 0,
    val selectedStopId: StopId? = null,
)

/** 线路详情 + 方向切换(flatMapLatest 免费取消旧轮询)+ 每站实时角标。 */
@OptIn(ExperimentalCoroutinesApi::class)
class RouteDetailViewModel(
    private val transit: TransitClient,
    private val history: HistoryRepository,
    private val favorites: FavoriteRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val routeId = RouteId(savedStateHandle.get<String>("routeId") ?: "")

    private val detail = MutableStateFlow<TransitOutcome<RouteDetail>?>(null)
    private val direction = MutableStateFlow<DirectionId?>(null)
    private val favorite = MutableStateFlow(false)
    private val selectedStop = MutableStateFlow<StopId?>(null)

    // 每秒时钟只在有订阅者时运行(WhileSubscribed),不随 VM 常驻
    private val now = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1_000.milliseconds)
        }
    }
    private var detailJob: Job? = null

    private val realtime: StateFlow<Realtime<RouteRealtime>> = direction
        .flatMapLatest { d ->
            if (d == null) flowOf(Realtime.Loading) else transit.observeRouteRealtime(routeId, d)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Realtime.Loading)

    /** 选中站的到站预报(FocusCard 数据源);未选中站时为 null。 */
    val arrivalsForSelected: StateFlow<Realtime<StopArrivals>?> = selectedStop
        .flatMapLatest { stopId ->
            if (stopId == null) flowOf(null) else transit.observeStopArrivals(stopId, routeId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val state: StateFlow<RouteDetailUiState> = combine(
        combine(detail, direction, realtime, favorite, now) { d, dir, rt, fav, nowMs ->
            RouteDetailUiState(detail = d, directionId = dir, realtime = rt, favorite = fav, nowMs = nowMs)
        },
        selectedStop,
    ) { s, sel -> s.copy(selectedStopId = sel) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RouteDetailUiState())

    init {
        loadDetail()
    }

    /** 详情加载失败后的手动重试;取消上一次在途请求,避免重复写状态。 */
    fun reloadDetail() {
        loadDetail()
    }

    private fun loadDetail() {
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            when (val outcome = transit.route(routeId)) {
                is TransitOutcome.Ok -> {
                    detail.value = outcome
                    direction.value = outcome.value.directions.firstOrNull()?.id
                    favorite.value = favorites.isFavorite(routeFavoriteKey(outcome.value.route.id))
                }
                is TransitOutcome.Err -> detail.value = outcome
            }
        }
    }

    /**
     * 退出详情时记录浏览历史:线路 + 当前方向 + 当前选中站(校验属于该方向),
     * 供历史行的「记录的站点/实时到站」参照。NonCancellable 保证 pop 后 ViewModel 清理仍能写完。
     */
    fun recordHistoryOnExit() {
        val route = detail.value?.getOrNull()?.route ?: return
        val dir = direction.value
        val stops = detail.value?.getOrNull()?.direction(dir ?: return)?.stops.orEmpty()
        val refStop = selectedStop.value?.takeIf { sel -> stops.any { it.stopId == sel } }
        viewModelScope.launch(NonCancellable) {
            history.recordBrowseRoute(route, refStopId = refStop, refDirectionId = dir)
        }
    }

    fun switchDirection(id: DirectionId) {
        direction.value = id
    }

    /** 选中站(toggle 语义:再点取消,仿 web 版);收藏与提醒以此为参照站。 */
    fun selectStop(id: StopId) {
        selectedStop.value = if (selectedStop.value == id) null else id
    }

    fun refresh() {
        direction.value?.let { transit.refresh(PollKey.Realtime(routeId, it)) }
    }

    /** 收藏线路:记录当前方向与页面所在站点(选中站,未选中回退首站),供主页实时到站尾部参照。 */
    fun toggleFavorite() {
        val d = detail.value?.getOrNull() ?: return
        val dir = direction.value ?: d.directions.firstOrNull()?.id
        val stops = d.directions.firstOrNull { it.id == dir }?.stops.orEmpty()
        val refStop = selectedStop.value?.takeIf { sel -> stops.any { it.stopId == sel } }
            ?: stops.firstOrNull()?.stopId
        viewModelScope.launch {
            favorites.toggleRoute(d.route, refStopId = refStop, refDirectionId = dir)
            favorite.value = favorites.isFavorite(routeFavoriteKey(d.route.id))
        }
    }
}
