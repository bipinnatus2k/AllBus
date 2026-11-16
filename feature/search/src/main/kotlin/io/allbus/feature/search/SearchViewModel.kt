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

    private val query = MutableStateFlow("")
    private val event = MutableSharedFlow<SearchEvent>(extraBufferCapacity = 1)

    val events: SharedFlow<SearchEvent> = event

    val state: StateFlow<SearchUiState> = query
        .debounce(200)
        .flatMapLatest { q ->
            flow {
                if (q.isBlank()) {
                    emit(SearchUiState(query = q))
                } else {
                    emit(SearchUiState(query = q, searching = true))
                    val outcome = search.searchRoutes(q)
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
        .combine(history.recent()) { ui, hist -> ui.copy(history = hist) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun onRouteSelected(route: RouteSummary) {
        viewModelScope.launch { history.recordRoute(route) }
        event.tryEmit(SearchEvent.NavigateRoute(route))
    }
}
