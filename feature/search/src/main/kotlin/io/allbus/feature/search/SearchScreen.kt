package io.allbus.feature.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.constraintlayout.compose.ConstraintLayout
import androidx.constraintlayout.compose.Dimension
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.component.text.SearchTextField
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary

/**
 * 搜索屏:防抖过滤目录 + 搜索历史(docs/architecture.md §12)。
 */
@Suppress("LongMethod") // 屏级组合:顶部搜索框 + 历史区 + 结果列表,拆分反而割裂状态
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    onNavigateRoute: (RouteSummary) -> Unit,
    viewModel: SearchViewModel,
    modifier: Modifier = Modifier,
    onNavigateStop: (String) -> Unit = {},
) {
    ProvideTopBarConfig(TopBarConfig(title = stringResource(R.string.search_title)))
    // 事件流只启动一次;回调经 rememberUpdatedState 取最新版本,避免重启收集
    val currentOnNavigateRoute by rememberUpdatedState(onNavigateRoute)
    val currentOnNavigateStop by rememberUpdatedState(onNavigateStop)
    LaunchedEffect(Unit) {
        viewModel.events.collect { e ->
            when (e) {
                is SearchEvent.NavigateRoute -> currentOnNavigateRoute(e.route)
                is SearchEvent.NavigateStop -> currentOnNavigateStop(e.stop.id.raw)
            }
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editMode by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.history.isEmpty()) {
        if (state.history.isEmpty()) editMode = false
    }

    Column(modifier.fillMaxSize()) {
        SearchTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .testTag("search/input"),
            placeholderText = stringResource(R.string.search_hint),
        )
        if (state.searching) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
//        state.error?.let { err ->
//            ErrorState(message = errorText(err), onRetry = null)
//        }
        var expanded by rememberSaveable { mutableStateOf(false) }
        LazyColumn(Modifier.fillMaxSize()) {
            if (state.query.isEmpty()) {
                if (state.history.isNotEmpty()) {
                    item(key = "history_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.search_history),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            if (editMode) {
                                TextButton(onClick = {
                                    viewModel.clearHistory()
                                    editMode = false
                                }) {
                                    Text(stringResource(R.string.search_delete_all))
                                }
                                TextButton(onClick = { editMode = false }) {
                                    Text(stringResource(R.string.search_done))
                                }
                            } else {
                                if (state.history.size > 4) {
                                    TextButton(onClick = { expanded = !expanded }) {
                                        Text(
                                            stringResource(
                                                if (expanded) R.string.search_collapse else R.string.search_expand,
                                            ),
                                        )
                                    }
                                }
                                IconButton(onClick = { editMode = true }) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.search_delete_all),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                    item(key = "history_chips") {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            maxLines = if (expanded || editMode) 10 else 2,
                        ) {
                            state.history.fastForEach { entry ->
                                HistoryChip(
                                    entry = entry,
                                    editMode = editMode,
                                    onClick = {
                                        when (entry.kind) {
                                            HistoryKind.ROUTE -> entry.refId?.let { id ->
                                                viewModel.onRouteSelected(RouteSummary(RouteId(id), entry.name))
                                            }

                                            HistoryKind.STOP -> entry.refId?.let(onNavigateStop)
                                            HistoryKind.QUERY -> viewModel.onQueryChange(entry.name)
                                        }
                                    },
                                    onLongClick = { editMode = true },
                                    onDelete = { viewModel.deleteHistory(entry) },
                                )
                            }
                        }
                    }
                }
            }
            items(
                state.results,
                key = { item ->
                    when (item) {
                        is SearchResultItem.Route -> "route:${item.summary.id.raw}"
                        is SearchResultItem.Stop -> "stop:${item.summary.id.raw}"
                    }
                },
            ) { item ->
                SearchListItem(
                    item = item,
                    onNavigateRoute = viewModel::onRouteSelected,
                    onNavigateStop = viewModel::onStopSelected,
                )
            }
        }
    }
}

@Composable
internal fun SearchListItem(
    item: SearchResultItem,
    onNavigateRoute: (RouteSummary) -> Unit,
    onNavigateStop: (StopSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (leadingIcon, title, subtitle, onClick) = when (item) {
        is SearchResultItem.Route -> SearchListItemContent(
            leadingIcon = Icons.Default.Route,
            title = item.summary.name,
            subtitle = item.summary.longName ?: stringResource(R.string.search_kind_route),
            onClick = { onNavigateRoute(item.summary) },
        )

        is SearchResultItem.Stop -> SearchListItemContent(
            leadingIcon = Icons.Filled.Place,
            title = item.summary.name,
            subtitle = stringResource(R.string.search_kind_stop),
            onClick = { onNavigateStop(item.summary) },
        )
    }

    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("search/result"),
    ) {
        ConstraintLayout(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            val (leadingRef, labelRef, descRef, trailingRef) = createRefs()

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.constrainAs(labelRef) {
                    start.linkTo(leadingRef.end, 12.dp)
                    top.linkTo(parent.top)
                    end.linkTo(trailingRef.start, 12.dp)
                    width = Dimension.fillToConstraints
                },
            )

            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.constrainAs(leadingRef) {
                    start.linkTo(parent.start)
                    top.linkTo(labelRef.top)
                    bottom.linkTo(labelRef.bottom)
                    height = Dimension.fillToConstraints
                    width = Dimension.ratio("1:1")
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.constrainAs(descRef) {
                        start.linkTo(labelRef.start)
                        top.linkTo(labelRef.bottom, 4.dp)
                        end.linkTo(trailingRef.start, 12.dp)
                        bottom.linkTo(parent.bottom)
                        width = Dimension.fillToConstraints
                    },
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.constrainAs(trailingRef) {
                    end.linkTo(parent.end)
                    top.linkTo(labelRef.top)
                    bottom.linkTo(if (subtitle.isNotBlank()) descRef.bottom else labelRef.bottom)
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class SearchListItemContent(
    val leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val subtitle: String,
    val onClick: () -> Unit,
)

@Preview
@Composable
private fun SearchListItemPreview() {
    MaterialTheme {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchListItem(
                item = SearchResultItem.Route(
                    RouteSummary(
                        id = RouteId("mock-route"),
                        name = "1路",
                        longName = "火车站—科技园",
                    ),
                ),
                onNavigateRoute = {},
                onNavigateStop = {},
            )
            SearchListItem(
                item = SearchResultItem.Stop(
                    StopSummary(
                        id = StopId("mock-stop"),
                        name = "人民广场",
                    ),
                ),
                onNavigateRoute = {},
                onNavigateStop = {},
            )
        }
    }
}

@Composable
internal fun HistoryChip(
    entry: HistoryEntry,
    editMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val leading: (@Composable () -> Unit)? = when (entry.kind) {
        HistoryKind.ROUTE -> {
            { Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) }
        }
        HistoryKind.STOP -> {
            { Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) }
        }
        HistoryKind.QUERY -> null
    }
    val trailing: (@Composable () -> Unit)? = if (editMode) {
        {
            IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    } else {
        null
    }

    AssistChip(
        onClick = { if (!editMode) onClick() else onLongClick() },
        label = { Text(entry.name, maxLines = 1) },
        leadingIcon = leading,
        trailingIcon = trailing,
        shape = CircleShape,
        modifier = Modifier.combinedClickable(
            onClick = { if (!editMode) onClick() },
            onLongClick = onLongClick,
        ),
    )
}
