package io.allbus.feature.routedetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.RouteRef
import io.allbus.core.data.SiteId
import io.allbus.core.data.SiteResolution
import io.allbus.core.data.StopRef
import io.allbus.core.data.TransitClient
import io.allbus.core.data.launchScopedNotices
import io.allbus.core.data.routeFavoriteKey
import io.allbus.core.data.toResolution
import io.allbus.core.designsystem.semantic.scopedNotices
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.FareQuery
import io.allbus.core.model.FareQuote
import io.allbus.core.model.Notice
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.TripModification
import io.allbus.core.model.distanceMetersTo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RouteDetailUiState(
    val detail: TransitOutcome<RouteDetail>? = null,
    val directionId: DirectionId? = null,
    val realtime: Realtime<RouteRealtime> = Realtime.Loading,
    val favorite: Boolean = false,
    val selectedStopId: StopId? = null,
    /** 首末站票价试算;null = 后端无 FARE_QUOTE 或未命中。 */
    val fareQuote: FareQuote? = null,
    /** route_detail 自带的静态改道(仅实现 route_detail 的后端);并入横幅展示。 */
    val staticModifications: List<TripModification> = emptyList(),
    /** 命中当前线路/方向的场景化公告(作用域公告;全局公告留在公告屏)。 */
    val scopedNotices: List<Notice> = emptyList(),
    /** 本屏后端已声明能力(§19:增强区块门控——票价/频率/改道/到站增强只在声明后展示)。 */
    val caps: Set<Capability> = emptySet(),
)

/**
 * 线路详情 + 方向切换(flatMapLatest 免费取消旧轮询)+ 每站实时角标。
 *
 * [site] 指明该线路属于哪个后端/城市(docs/multi-backend.md §7);null = 主站点
 * (旧路由/旧深链的兼容路径,与 P1 之前行为一致)。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RouteDetailViewModel(
    private val transit: TransitClient,
    private val history: HistoryRepository,
    private val favorites: FavoriteRepository,
    val routeId: RouteId,
    /** 本屏线路所属站点;null = 主站点(docs multi-backend.md §7)。 */
    val site: SiteId? = null,
    /** 进入时用于自动选最近站;null = 无法定位,退回首站。 */
    private val location: LocationProvider? = null,
) : ViewModel() {

    private val detail = MutableStateFlow<TransitOutcome<RouteDetail>?>(null)
    private val direction = MutableStateFlow<DirectionId?>(null)
    private val selectedStop = MutableStateFlow<StopId?>(null)
    private val fareQuote = MutableStateFlow<FareQuote?>(null)
    private val notices = MutableStateFlow<List<Notice>>(emptyList())
    private val caps = MutableStateFlow<Set<Capability>>(emptySet())

    private var detailJob: Job? = null
    private var fareQuoteJob: Job? = null

    /** 收藏状态流(工单 14:不再一次性读;toggle 后自动更新,key 由详情路由定型)。 */
    private val favorite: Flow<Boolean> = detail
        .map { d -> (d as? TransitOutcome.Ok)?.value?.route?.id }
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id == null) flowOf(false) else favorites.isFavoriteFlow(routeFavoriteKey(id, site))
        }

    private val realtime: StateFlow<Realtime<RouteRealtime>> = direction
        .flatMapLatest { d ->
            if (d == null) {
                flowOf(Realtime.Loading)
            } else {
                site?.let { transit.observeRouteRealtime(RouteRef(it, routeId), d) }
                    ?: transit.observeRouteRealtime(routeId, d)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Realtime.Loading)

    /** 选中站的到站预报(FocusCard 数据源);未选中站时为 null。 */
    val arrivalsForSelected: StateFlow<Realtime<StopArrivals>?> = selectedStop
        .flatMapLatest { stopId ->
            if (stopId == null) {
                flowOf(null)
            } else {
                site?.let { transit.observeStopArrivals(StopRef(it, stopId), routeId) }
                    ?: transit.observeStopArrivals(stopId, routeId)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // 注意:不要把「每秒时钟」并进 UI state —— 那会让整屏(以及顶栏配置)每秒重组;
    // 「N 秒前更新」由 UpdatedCaption 叶子自己 tick。
    val state: StateFlow<RouteDetailUiState> = combine(
        detail,
        direction,
        realtime,
        favorite,
        fareQuote,
    ) { d, dir, rt, fav, quote ->
        // route_detail 携带的静态改道并入实时改道(仅实现 route_detail 的自定义后端只有这一路)
        RouteDetailUiState(
            detail = d,
            directionId = dir,
            realtime = rt,
            favorite = fav,
            fareQuote = quote,
            staticModifications = d?.getOrNull()?.modifications.orEmpty(),
        )
    }
        .combine(notices) { s, allNotices ->
            val route = (s.detail as? TransitOutcome.Ok)?.value?.route
            s.copy(
                scopedNotices = scopedNotices(
                    allNotices,
                    agencyId = route?.agencyId,
                    routeId = routeId,
                    directionId = s.directionId,
                    routeType = route?.routeTypeCode,
                ),
            )
        }
        .combine(selectedStop) { s, sel -> s.copy(selectedStopId = sel) }
        .combine(caps) { s, declared -> s.copy(caps = declared) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RouteDetailUiState())

    init {
        loadDetail()
        loadNotices()
        loadCaps()
    }

    /** 增强区块门控基线(§19):init 与 reloadDetail 各读一次(无能力变化观察;GTFS 派生能力重试时补齐)。 */
    private fun loadCaps() {
        viewModelScope.launch { caps.value = transit.capabilities(site) }
    }

    /** 详情加载失败后的手动重试;取消上一次在途请求,避免重复写状态。 */
    fun reloadDetail() {
        loadDetail()
        loadCaps() // GTFS 派生能力在摄入后才并入 manifest,重试时可能已变化
    }

    private fun loadDetail() {
        detailJob?.cancel()
        fareQuoteJob?.cancel()
        fareQuote.value = null
        detailJob = viewModelScope.launch {
            when (val outcome = site?.let { transit.route(RouteRef(it, routeId)) } ?: transit.route(routeId)) {
                is TransitOutcome.Ok -> {
                    detail.value = outcome
                    val first = outcome.value.directions.firstOrNull()?.id
                    direction.value = first
                    // 卡片必须始终有选中站:先落首站,定位到达后再尽量升级为最近站
                    selectedStop.value = first?.let { outcome.value.direction(it)?.stops?.firstOrNull()?.stopId }
                    first?.let {
                        loadFareQuote(outcome.value, it)
                        autoSelectNearest(outcome.value, it)
                    }
                }
                is TransitOutcome.Err -> detail.value = outcome
            }
        }
    }

    /**
     * 自动选中离用户最近的站点(进入时):
     * 立刻选中首站保证卡片不空,定位结果回来后仅在用户尚未手选时替换为最近站;
     * 无定位/站点无坐标 → 保持首站。
     */
    private fun autoSelectNearest(currentDetail: RouteDetail, directionId: DirectionId) {
        val provider = location ?: return
        val initial = selectedStop.value
        viewModelScope.launch {
            val point = provider.lastKnownLocation() ?: return@launch
            if (selectedStop.value != initial || direction.value != directionId) return@launch // 用户已手选/已换向
            val nearest = currentDetail.direction(directionId)?.stops.orEmpty()
                .mapNotNull { stop -> stop.position?.let { stop to it } }
                .minByOrNull { (_, position) -> point.distanceMetersTo(position) }
                ?: return@launch
            selectedStop.value = nearest.first.stopId
        }
    }

    /** 首末站票价试算(数据存在才展示;后端无 FARE_QUOTE 时静默保持 null)。 */
    private fun loadFareQuote(detail: RouteDetail, directionId: DirectionId) {
        fareQuoteJob?.cancel()
        fareQuote.value = null
        val direction = detail.direction(directionId) ?: return
        val first = direction.stops.firstOrNull() ?: return
        val last = direction.stops.lastOrNull() ?: return
        if (first.stopId == last.stopId) return // 环线单站起终点无意义
        fareQuoteJob = viewModelScope.launch {
            val query = FareQuery(
                fromStopId = first.stopId,
                toStopId = last.stopId,
                routeId = detail.route.id,
                directionId = directionId,
            )
            val outcome = site?.let { transit.fareQuote(it, query) } ?: transit.fareQuote(query)
            fareQuote.value = (outcome as? TransitOutcome.Ok)?.value
        }
    }

    /**
     * 场景化公告:独立协程加载,失败静默(不阻塞详情/到站;无作用域公告时横幅整块隐藏)。
     * 取数在 launchScopedNotices;过滤按线路/方向/机构/routeType 在 state combine 中完成。
     */
    private fun loadNotices() {
        viewModelScope.launchScopedNotices(transit, site) { notices.value = it }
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
            history.recordBrowseRoute(route, refStopId = refStop, refDirectionId = dir, site = site)
        }
    }

    fun switchDirection(id: DirectionId) {
        direction.value = id
        val detail = detail.value?.getOrNull() ?: return
        // 选中站必须存在于新方向;否则回退新方向首站(卡片始终有内容)
        val stops = detail.direction(id)?.stops.orEmpty()
        if (stops.none { it.stopId == selectedStop.value }) {
            selectedStop.value = stops.firstOrNull()?.stopId
        }
        loadFareQuote(detail, id)
    }

    /** 选中站:详情页始终保留一个参照站(点已选中的站不取消,避免卡片消失)。 */
    fun selectStop(id: StopId) {
        selectedStop.value = id
    }

    fun refresh() {
        val d = direction.value ?: return
        viewModelScope.launch {
            // 工单 03:调用方不再拼 PollKey,站点解算在数据层;键对不上返回 false 可提示
            transit.refreshRouteRealtime(site.toResolution(), routeId, d)
        }
    }

    /** 收藏线路:记录当前方向与页面所在站点(选中站,未选中回退首站),供主页实时到站尾部参照。 */
    fun toggleFavorite() {
        val d = detail.value?.getOrNull() ?: return
        val dir = direction.value ?: d.directions.firstOrNull()?.id
        val stops = d.directions.firstOrNull { it.id == dir }?.stops.orEmpty()
        val refStop = selectedStop.value?.takeIf { sel -> stops.any { it.stopId == sel } }
            ?: stops.firstOrNull()?.stopId
        viewModelScope.launch {
            favorites.toggleRoute(d.route, refStopId = refStop, refDirectionId = dir, site = site)
            // 收藏状态由 favorite 流自动跟随(existsFlow),不再手工回写
        }
    }
}
