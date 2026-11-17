package io.allbus.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.SearchRepository
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.TransitError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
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

/** 搜索屏状态(docs/architecture.md §12)。 */
data class SearchUiState(
    val query: String = "",
    val results: List<RouteSummary> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val searching: Boolean = false,
    val error: TransitError? = null,
)

sealed interface SearchEvent {
    data class NavigateRoute(val route: RouteSummary) : SearchEvent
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
                    val outcome = search.searchRoutes(q)
                    if (outcome.getOrNull() != null) history.recordSearchQuery(q.trim())
                    emit(
                        SearchUiState(
                            query = q,
                            results = outcome.getOrNull().orEmpty(),
                            searching = false,
                            error = outcome.errorOrNull(),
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

    fun onRouteSelected(route: RouteSummary) {
        viewModelScope.launch { history.recordSearchRoute(route) }
        event.tryEmit(SearchEvent.NavigateRoute(route))
    }

    fun deleteHistory(entry: HistoryEntry) {
        viewModelScope.launch { history.deleteSearchEntry(entry) }
    }

    fun clearHistory() {
        viewModelScope.launch { history.clearSearchHistory() }
    }
}
