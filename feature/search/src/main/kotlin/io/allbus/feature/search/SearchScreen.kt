package io.allbus.feature.search

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.component.text.QuarkTextField
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.designsystem.R as DesignsystemR
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary

/**
 * 搜索屏:防抖过滤目录 + 搜索历史(docs/architecture.md §12);统一顶栏(Scaffold 移入屏内)。
 */
@Suppress("LongMethod") // 屏级组合:顶部搜索框 + 历史区 + 结果列表,拆分反而割裂状态
@Composable
fun SearchScreen(
    onNavigateRoute: (RouteSummary) -> Unit,
    viewModel: SearchViewModel,
    modifier: Modifier = Modifier,
    onNavigateStop: (String) -> Unit = {},
) {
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
    // 历史清空后退出编辑态:同步写,走 SideEffect 即可(无需协程)。
    SideEffect(state.history.isEmpty()) {
        if (state.history.isEmpty()) editMode = false
    }

    AppScaffold(modifier = modifier, title = stringResource(R.string.search_title)) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            QuarkTextField(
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
                    contentType = { item ->
                        when (item) {
                            is SearchResultItem.Route -> "route"
                            is SearchResultItem.Stop -> "stop"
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
            subtitle = item.summary.longName ?: stringResource(DesignsystemR.string.search_kind_route),
            onClick = { onNavigateRoute(item.summary) },
        )

        is SearchResultItem.Stop -> SearchListItemContent(
            leadingIcon = Icons.Filled.Place,
            title = item.summary.name,
            subtitle = stringResource(DesignsystemR.string.search_kind_stop),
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
        // 行内只有图标+两行文本+箭头:Row/Column 比每项一个 ConstraintLayout(求解器)轻得多。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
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
        // 点击/长按统一由外层 combinedClickable 处理,芯片自身留空避免二次导航与双 pointer 输入。
        onClick = {},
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

// region Preview

/** 历史芯片:线路 / 站点 / 纯查询词(无图标),编辑态带删除钮。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HistoryChipPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HistoryChip(
                    entry = HistoryEntry(kind = HistoryKind.ROUTE, refId = "1", name = "1路"),
                    editMode = false,
                    onClick = {},
                    onLongClick = {},
                    onDelete = {},
                )
                HistoryChip(
                    entry = HistoryEntry(kind = HistoryKind.STOP, refId = "s1", name = "中心站"),
                    editMode = false,
                    onClick = {},
                    onLongClick = {},
                    onDelete = {},
                )
                HistoryChip(
                    entry = HistoryEntry(kind = HistoryKind.QUERY, refId = null, name = "人民广场"),
                    editMode = true,
                    onClick = {},
                    onLongClick = {},
                    onDelete = {},
                )
            }
        }
    }
}

// endregion
