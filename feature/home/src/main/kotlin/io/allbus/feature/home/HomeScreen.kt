package io.allbus.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.designsystem.semantic.EmptyState

private enum class HomePanel { HISTORY, FAVORITES, NEARBY }

private data class HomeItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val status: String,
    val onClick: (() -> Unit)?,
)

/** 主页:三个纵向面板(历史/收藏/附近),每面板最多预览 5 条,支持“更多”展开至全屏。 */
@Composable
fun HomeScreen(
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
    viewModel: HomeViewModel,
) {
    ProvideTopBarConfig(TopBarConfig(title = stringResource(R.string.home_title)))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf<HomePanel?>(null) }

    val historyItems = state.history.map { it.toHomeItem(onNavigateRoute, onNavigateStop) }
    val favoriteItems = state.favorites.map { it.toHomeItem(onNavigateRoute, onNavigateStop) }
    val nearbyItems = emptyList<HomeItem>()

    AnimatedContent(
        targetState = expanded,
        label = "home_panel_expand",
        transitionSpec = {
            fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(180))
        },
        modifier = Modifier.fillMaxSize(),
    ) { target ->
        if (target == null) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "history") {
                    PanelSection(
                        panel = HomePanel.HISTORY,
                        title = stringResource(R.string.home_tab_history),
                        items = historyItems,
                        emptyText = stringResource(R.string.home_empty_history),
                        expanded = false,
                        onMoreClick = { expanded = HomePanel.HISTORY },
                    )
                }
                item(key = "favorites") {
                    PanelSection(
                        panel = HomePanel.FAVORITES,
                        title = stringResource(R.string.home_tab_favorites),
                        items = favoriteItems,
                        emptyText = stringResource(R.string.home_empty_favorites),
                        expanded = false,
                        onMoreClick = { expanded = HomePanel.FAVORITES },
                    )
                }
                item(key = "nearby") {
                    PanelSection(
                        panel = HomePanel.NEARBY,
                        title = stringResource(R.string.home_tab_nearby),
                        items = nearbyItems,
                        emptyText = stringResource(R.string.home_nearby_placeholder),
                        expanded = false,
                        onMoreClick = { expanded = HomePanel.NEARBY },
                    )
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        } else {
            val (title, items, emptyText) = when (target) {
                HomePanel.HISTORY -> Triple(
                    stringResource(R.string.home_tab_history),
                    historyItems,
                    stringResource(R.string.home_empty_history),
                )

                HomePanel.FAVORITES -> Triple(
                    stringResource(R.string.home_tab_favorites),
                    favoriteItems,
                    stringResource(R.string.home_empty_favorites),
                )

                HomePanel.NEARBY -> Triple(
                    stringResource(R.string.home_tab_nearby),
                    nearbyItems,
                    stringResource(R.string.home_nearby_placeholder),
                )
            }
            PanelSection(
                panel = target,
                title = title,
                items = items,
                emptyText = emptyText,
                expanded = true,
                onMoreClick = { expanded = null },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun PanelSection(
    panel: HomePanel,
    title: String,
    items: List<HomeItem>,
    emptyText: String,
    expanded: Boolean,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(if (expanded) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onMoreClick) {
                    Text(
                        text = stringResource(
                            if (expanded) R.string.home_collapse else R.string.home_more,
                        ),
                    )
                }
            }

            val visibleItems = if (expanded) items else items.take(5)
            if (visibleItems.isEmpty()) {
                EmptyState(emptyText)
            } else if (expanded) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(visibleItems, key = { it.key }) { item ->
                        BriefStatusCard(item = item)
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    visibleItems.forEach { item ->
                        BriefStatusCard(item = item)
                    }
                }
            }
        }
    }
}

@Composable
private fun BriefStatusCard(item: HomeItem) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (item.onClick != null) Modifier.clickable(onClick = item.onClick) else Modifier)
            .padding(vertical = 6.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = item.status,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun HistoryEntry.toHomeItem(
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
): HomeItem {
    val subtitle = when (kind) {
        HistoryKind.ROUTE -> stringResource(R.string.search_kind_route)
        HistoryKind.STOP -> stringResource(R.string.search_kind_stop)
        HistoryKind.QUERY -> stringResource(R.string.search_kind_query)
    }
    val onClick = when (kind) {
        HistoryKind.ROUTE -> refId?.let { id -> { onNavigateRoute(id, name) } }
        HistoryKind.STOP -> refId?.let { id -> { onNavigateStop(id) } }
        HistoryKind.QUERY -> null
    }
    return HomeItem(
        key = "history:$id:${kind.raw}:${refId ?: name}",
        title = name,
        subtitle = subtitle,
        status = "—",
        onClick = onClick,
    )
}

@Composable
private fun FavoriteEntry.toHomeItem(
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
): HomeItem {
    val subtitle = if (type == "route") {
        stringResource(R.string.search_kind_route)
    } else {
        stringResource(R.string.search_kind_stop)
    }
    val onClick = when (type) {
        "route" -> ({ onNavigateRoute(refId, name) })
        "stop" -> ({ onNavigateStop(refId) })
        else -> null
    }
    return HomeItem(
        key = "favorite:$type:$refId",
        title = name,
        subtitle = subtitle,
        status = "—",
        onClick = onClick,
    )
}
