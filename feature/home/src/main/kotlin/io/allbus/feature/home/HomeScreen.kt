package io.allbus.feature.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.HistoryEntry
import io.allbus.core.designsystem.semantic.EmptyState

private enum class HomeTab { HISTORY, FAVORITES, NEARBY }

/** 主页:历史/收藏(真实数据)+ 附近占位。 */
@Composable
fun HomeScreen(
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
    viewModel: HomeViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.home_tab_history)) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.home_tab_favorites)) })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text(stringResource(R.string.home_tab_nearby)) })
        }
        when (HomeTab.entries[tab]) {
            HomeTab.HISTORY -> HistoryList(state.history, onNavigateRoute, onNavigateStop)
            HomeTab.FAVORITES -> FavoritesList(state.favorites, onNavigateRoute, onNavigateStop)
            HomeTab.NEARBY -> EmptyState(stringResource(R.string.home_nearby_placeholder))
        }
    }
}

@Composable
private fun HistoryList(
    history: List<HistoryEntry>,
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
) {
    if (history.isEmpty()) {
        EmptyState(stringResource(R.string.home_empty_history))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(history, key = { it.kind + (it.refId ?: it.name) }) { entry ->
            Card(
                onClick = {
                    when (entry.kind) {
                        "route" -> entry.refId?.let { onNavigateRoute(it, entry.name) }
                        "stop" -> entry.refId?.let(onNavigateStop)
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        when (entry.kind) {
                            "route" -> stringResource(R.string.search_kind_route)
                            "stop" -> stringResource(R.string.search_kind_stop)
                            else -> stringResource(R.string.search_kind_query)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoritesList(
    favorites: List<FavoriteEntry>,
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
) {
    if (favorites.isEmpty()) {
        EmptyState(stringResource(R.string.home_empty_favorites))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(favorites, key = { it.type + it.refId }) { fav ->
            Card(
                onClick = {
                    when (fav.type) {
                        "route" -> onNavigateRoute(fav.refId, fav.name)
                        "stop" -> onNavigateStop(fav.refId)
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(fav.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (fav.type == "route") stringResource(R.string.search_kind_route)
                        else stringResource(R.string.search_kind_stop),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
