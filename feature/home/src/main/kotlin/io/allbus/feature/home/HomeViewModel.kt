package io.allbus.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(
    val history: List<HistoryEntry> = emptyList(),
    val favorites: List<FavoriteEntry> = emptyList(),
)

/** 主页:浏览历史路线/收藏(docs/architecture.md §12);附近 Tab 占位。 */
class HomeViewModel(
    history: HistoryRepository,
    favorites: FavoriteRepository,
) : ViewModel() {

    val state: StateFlow<HomeUiState> = combine(
        history.recentBrowsedRoutes(),
        favorites.favorites(),
    ) { hist, favs ->
        HomeUiState(history = hist, favorites = favs)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
}
