package io.allbus.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.Fanout
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.SearchRepository
import io.allbus.core.data.SiteId
import io.allbus.core.data.SiteResolution
import io.allbus.core.data.resolveSite
import io.allbus.core.data.toResolution
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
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

/** 搜索屏状态(docs/architecture.md §12)。 */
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
)

sealed interface SearchEvent {
    data class NavigateRoute(val site: SiteId, val route: RouteSummary) : SearchEvent
    data class NavigateStop(val site: SiteId, val stop: StopSummary) : SearchEvent
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val search: SearchRepository,
    private val history: HistoryRepository,
) : ViewModel() {

    // 输入值立即可见;只有搜索请求走 200ms 防抖
    private val queryInput = MutableStateFlow("")
    private val event = MutableSharedFlow<SearchEvent>(extraBufferCapacity = 1)

    val events: SharedFlow<SearchEvent> = event

    private val results = queryInput
        .debounce(200)
        .flatMapLatest { q ->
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

    val state: StateFlow<SearchUiState> = combine(queryInput, results, history.recentSearches()) { input, result, hist ->
        result.copy(
            query = input,
            history = hist,
            // 防抖等待期内也显示搜索中,避免旧结果看起来像新查询的结果
            searching = result.searching || (input.isNotBlank() && input != result.query),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    fun onQueryChange(value: String) {
        queryInput.value = value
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

    fun deleteHistory(entry: HistoryEntry) {
        viewModelScope.launch { history.deleteSearchEntry(entry) }
    }

    fun clearHistory() {
        viewModelScope.launch { history.clearSearchHistory() }
    }
}
