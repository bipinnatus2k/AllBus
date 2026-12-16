package io.allbus.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.SearchRepository
import io.allbus.core.data.SiteId
import io.allbus.core.data.resolveSite
import io.allbus.core.data.toResolution
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 搜索结果项:携带**来源站点**(docs/multi-backend.md §9.1)。
 * 跳详情时用 site 定位后端/城市,否则只能落到主站点、跳错后端。
 */
sealed interface SearchResultItem {
    val site: SiteId

    /** 来源的展示名(后端名 / 城市名),仅在多来源时由 UI 显示。 */
    val sourceLabel: String?

    data class Route(
        override val site: SiteId,
        val summary: RouteSummary,
        override val sourceLabel: String? = null,
    ) : SearchResultItem

    data class Stop(
        override val site: SiteId,
        val summary: StopSummary,
        override val sourceLabel: String? = null,
    ) : SearchResultItem
}

/**
 * 搜索分段过滤器(设计稿「快捷筛选」/「搜索结果」同一控件,工单 08 口径):
 * 初始态点选即写入此状态并进入结果态;结果态切换只本地过滤已加载结果、不重查后端。
 */
enum class SearchFilterKind {
    ALL,
    ROUTE,
    STOP,
}

/** 计数(本地派生):总数 = 线路 + 站点两组命中之和(N5)。 */
data class SearchCounts(
    val total: Int = 0,
    val routes: Int = 0,
    val stops: Int = 0,
)

/**
 * 「最近浏览」的时间标签(语言无关的中间形态;文案在 UI 用资源拼,避免 VM 写死中文)。
 */
sealed interface BrowsedWhen {
    data class Today(val hhmm: String) : BrowsedWhen
    data class Yesterday(val hhmm: String) : BrowsedWhen
    data class Date(val text: String) : BrowsedWhen
}

/**
 * 「最近浏览」简条目(Q-d):名称 + 时间标签 + 跳转引用;时间由 VM 按注入时钟归档,
 * 文案在界面用资源格式化。
 */
data class RecentBrowseItem(
    val entry: HistoryEntry,
    val whenLabel: BrowsedWhen?,
)

/**
 * 搜索屏主状态(纯展示派生结果,过滤/计数逻辑在 [associateFiltered] / [countResults]):
 * - [filter] 分段过滤器(初始态「快捷筛选」与结果态分段筛选共用同一状态);
 * - [filteredResults] 按 [filter] 过滤后的可见结果,顺序保持「先线路后站点」;
 * - [counts] 两组命中计数(总数与分组数,本地计数);
 * - [hasSearched] 是否已进入结果态(查询非空,含防抖等待/搜索中);
 * - [showEmpty] 无结果态判定(已搜完、无错误、总数为 0);
 * - [error] 整页错误(两路皆失败且无结果),界面渲染「网络连接异常」;
 * - [partialFailure] 部分失败(有结果但某一路失败),界面在结果区给轻提示与重试;
 * - [recentBrowsed] 最近浏览简条目(工单 01 的 `recentBrowsed` + `browsedAt`)。
 */
data class SearchUiState(
    val query: String = "",
    val results: List<SearchResultItem> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val searching: Boolean = false,
    val error: TransitError? = null,
    /** 多于一个站点贡献了结果时才为 true:UI 据此显示来源标签。 */
    val multiSource: Boolean = false,
    /** 部分站点失败:结果仍可用,给一条轻提示而不是整屏错误。 */
    val partialFailure: Boolean = false,
    val filter: SearchFilterKind = SearchFilterKind.ALL,
    val recentBrowsed: List<RecentBrowseItem> = emptyList(),
) {
    /** 分段过滤后的可见结果(本地过滤,不重查)。 */
    val filteredResults: List<SearchResultItem> get() = results.associateFiltered(filter)

    /** 两组命中计数(本地计数:N5 总数为两组之和)。 */
    val counts: SearchCounts get() = results.countResults()

    /** 是否已进入结果态:查询非空(含防抖等待/搜索中)。 */
    val hasSearched: Boolean get() = query.isNotBlank()

    /** 无结果态:已搜完、无整页错误、总数为 0(部分失败且无结果归整页错误,不进此态)。 */
    val showEmpty: Boolean
        get() = hasSearched && !searching && error == null && counts.total == 0
}

/** 分段过滤(纯逻辑,可单测):ALL 全量;ROUTE 只线路;STOP 只站点;顺序不变。 */
fun List<SearchResultItem>.associateFiltered(filter: SearchFilterKind): List<SearchResultItem> =
    when (filter) {
        SearchFilterKind.ALL -> this
        SearchFilterKind.ROUTE -> filterIsInstance<SearchResultItem.Route>()
        SearchFilterKind.STOP -> filterIsInstance<SearchResultItem.Stop>()
    }

/** 两组命中计数(纯逻辑,可单测):总数 = 线路 + 站点。 */
fun List<SearchResultItem>.countResults(): SearchCounts {
    var routes = 0
    var stops = 0
    forEach { item ->
        when (item) {
            is SearchResultItem.Route -> routes++
            is SearchResultItem.Stop -> stops++
        }
    }
    return SearchCounts(total = routes + stops, routes = routes, stops = stops)
}

/**
 * 最近浏览时间归档(纯逻辑,可单测):
 * 今天 → [BrowsedWhen.Today];昨天 → [BrowsedWhen.Yesterday];其余当年 → [BrowsedWhen.Date]「MM-dd」;
 * 跨年 → 「yyyy-MM-dd」。[browsedAt] 为 null 时返回 null,界面不渲染时间。
 */
fun formatBrowsedAt(
    browsedAt: Long?,
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): BrowsedWhen? {
    if (browsedAt == null) return null
    val browsed = Instant.ofEpochMilli(browsedAt).atZone(zone)
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val browsedDate = browsed.toLocalDate()
    val time = browsed.format(timeOnlyFormatter)
    return when {
        browsedDate == today -> BrowsedWhen.Today(time)
        browsedDate == today.minusDays(1) -> BrowsedWhen.Yesterday(time)
        browsedDate.year == today.year -> BrowsedWhen.Date(browsed.format(monthDayFormatter))
        else -> BrowsedWhen.Date(browsed.format(fullDateFormatter))
    }
}

private val timeOnlyFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val monthDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
private val fullDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

/**
 * 把浏览条目装配为简条目(纯逻辑,可单测):只留 ROUTE/STOP(QUERY 无可跳目标),
 * 按最近在前截断到 [limit]。
 */
fun List<HistoryEntry>.toRecentBrowseItems(
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    limit: Int = RECENT_BROWSED_LIMIT,
): List<RecentBrowseItem> =
    filter { it.kind == HistoryKind.ROUTE || it.kind == HistoryKind.STOP }
        .take(limit)
        .map { entry -> RecentBrowseItem(entry, formatBrowsedAt(entry.browsedAt, nowMillis, zone)) }

/** 最近浏览条数(简条目组,5–10 区间内取 8)。 */
const val RECENT_BROWSED_LIMIT = 8

sealed interface SearchEvent {
    data class NavigateRoute(val site: SiteId, val route: RouteSummary) : SearchEvent
    data class NavigateStop(val site: SiteId, val stop: StopSummary) : SearchEvent
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val search: SearchRepository,
    private val history: HistoryRepository,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {

    // 输入值立即可见;只有搜索请求走 200ms 防抖
    private val queryInput = MutableStateFlow("")
    private val filterInput = MutableStateFlow(SearchFilterKind.ALL)

    // 重试触发:映射为当前输入值直接重查(跳过 200ms 防抖,与输入同路径,不另造请求逻辑)
    private val retryInput = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val event = MutableSharedFlow<SearchEvent>(extraBufferCapacity = 1)

    val events: SharedFlow<SearchEvent> = event

    private val results = merge(
        queryInput.debounce(200),
        retryInput.map { queryInput.value },
    ).flatMapLatest { q ->
        flow {
            if (q.isBlank()) {
                emit(SearchUiState(query = q))
            } else {
                emit(SearchUiState(query = q, searching = true))
                val (routeFanout, stopFanout) = coroutineScope {
                    val routes = async { search.searchRoutes(q) }
                    val stops = async { search.searchStops(q) }
                    routes.await() to stops.await()
                }
                if (routeFanout.items.isNotEmpty() || stopFanout.items.isNotEmpty()) {
                    history.recordSearchQuery(q.trim())
                }
                val labels = search.sourceLabels(
                    (routeFanout.items.map { it.site } + stopFanout.items.map { it.site }).toSet(),
                )
                val items = buildList {
                    // 顺序即扇出排序:命中覆盖的站点在前(docs §9.1)
                    routeFanout.items.forEach { hit ->
                        add(SearchResultItem.Route(hit.site, hit.summary, labels[hit.site]))
                    }
                    stopFanout.items.forEach { hit ->
                        add(SearchResultItem.Stop(hit.site, hit.summary, labels[hit.site]))
                    }
                }
                val all = routeFanout.items.size + stopFanout.items.size
                emit(
                    SearchUiState(
                        query = q,
                        results = items,
                        searching = false,
                        // 有结果时即便部分站点失败也不报错(部分失败只作轻提示)
                        error = (routeFanout.errorOrNull() ?: stopFanout.errorOrNull())
                            ?.takeIf { all == 0 },
                        multiSource = labels.size > 1,
                        partialFailure = all > 0 &&
                            (routeFanout.partiallyFailed || stopFanout.partiallyFailed),
                    ),
                )
            }
        }
    }
        // combine 需要每个上游先发一次值;否则输入变化要等 200ms 才会反映到 state
        .onStart { emit(SearchUiState()) }

    val state: StateFlow<SearchUiState> = combine(
        queryInput,
        results,
        history.recentSearches(),
        history.recentBrowsed(RECENT_BROWSED_LIMIT),
        filterInput,
    ) { input, result, hist, browsed, filter ->
        result.copy(
            query = input,
            history = hist,
            filter = filter,
            recentBrowsed = browsed.toRecentBrowseItems(clock(), zone),
            // 防抖等待期内也显示搜索中,避免旧结果看起来像新查询的结果
            searching = result.searching || (input.isNotBlank() && input != result.query),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    fun onQueryChange(value: String) {
        queryInput.value = value
    }

    /** 分段筛选:初始态点选写入并进入结果态;结果态切换只本地过滤已加载结果。 */
    fun onFilterChange(filter: SearchFilterKind) {
        filterInput.value = filter
    }

    /** 重新搜索(无结果「重新搜索」/整页错误「重新加载」/部分失败「重试」共用):重查当前 query。 */
    fun onRetrySearch() {
        retryInput.tryEmit(Unit)
    }

    /** 选中线路:带上来源站点,详情页据此定位后端/城市。 */
    fun onRouteSelected(site: SiteId, route: RouteSummary) {
        viewModelScope.launch { history.recordSearchRoute(route, site) }
        event.tryEmit(SearchEvent.NavigateRoute(site, route))
    }

    fun onStopSelected(site: SiteId, stop: StopSummary) {
        viewModelScope.launch { history.recordSearchStop(stop, site) }
        event.tryEmit(SearchEvent.NavigateStop(site, stop))
    }

    /**
     * 搜索历史条目 → 线路。条目自带 site(P3 起持久化);旧行 site=null 时落到主站点。
     * 这不违反不变量 A:仍是"显式引用解析",只是引用缺少站点时用主站点兜底。
     */
    fun onHistoryRouteSelected(route: RouteSummary, site: SiteId? = null) {
        viewModelScope.launch {
            val resolved = site.toResolution().resolveSite { search.primarySite() }
            history.recordSearchRoute(route, resolved)
            if (resolved != null) event.tryEmit(SearchEvent.NavigateRoute(resolved, route))
        }
    }

    fun onHistoryStopSelected(stop: StopSummary, site: SiteId? = null) {
        viewModelScope.launch {
            val resolved = site.toResolution().resolveSite { search.primarySite() }
            history.recordSearchStop(stop, resolved)
            if (resolved != null) event.tryEmit(SearchEvent.NavigateStop(resolved, stop))
        }
    }

    /** 最近浏览条目 → 线路(带条目 site,缺失时主站点兜底,与历史条目同口径)。 */
    fun onBrowseRouteSelected(route: RouteSummary, site: SiteId? = null) {
        viewModelScope.launch {
            val resolved = site.toResolution().resolveSite { search.primarySite() }
            history.recordSearchRoute(route, resolved)
            if (resolved != null) event.tryEmit(SearchEvent.NavigateRoute(resolved, route))
        }
    }

    /** 最近浏览条目 → 站点(带条目 site,缺失时主站点兜底,与历史条目同口径)。 */
    fun onBrowseStopSelected(stop: StopSummary, site: SiteId? = null) {
        viewModelScope.launch {
            val resolved = site.toResolution().resolveSite { search.primarySite() }
            history.recordSearchStop(stop, resolved)
            if (resolved != null) event.tryEmit(SearchEvent.NavigateStop(resolved, stop))
        }
    }

    fun deleteHistory(entry: HistoryEntry) {
        viewModelScope.launch { history.deleteSearchEntry(entry) }
    }

    fun clearHistory() {
        viewModelScope.launch { history.clearSearchHistory() }
    }
}
