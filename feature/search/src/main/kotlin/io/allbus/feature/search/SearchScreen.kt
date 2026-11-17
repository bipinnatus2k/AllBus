package io.allbus.feature.search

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.data.HistoryEntry
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary

/**
 * 搜索屏:防抖过滤目录 + 搜索历史(docs/architecture.md §12)。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    onNavigateRoute: (RouteSummary) -> Unit,
    onNavigateStop: (String) -> Unit = {},
    viewModel: SearchViewModel,
) {
    ProvideTopBarConfig(TopBarConfig(title = stringResource(R.string.search_title)))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editMode by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { e ->
            when (e) {
                is SearchEvent.NavigateRoute -> onNavigateRoute(e.route)
            }
        }
    }
    LaunchedEffect(state.history.isEmpty()) {
        if (state.history.isEmpty()) editMode = false
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .testTag("search/input"),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            singleLine = true,
        )
        if (state.searching) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        state.error?.let { err ->
            ErrorState(message = errorText(err), onRetry = null)
        }
        LazyColumn(Modifier.fillMaxSize()) {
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
                            IconButton(onClick = { editMode = true }) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.search_delete_all),
                                )
                            }
                        }
                    }
                }
                item(key = "history_chips") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            maxLines = if (expanded || editMode) Int.MAX_VALUE else 2,
                        ) {
                            state.history.forEach { entry ->
                                HistoryChip(
                                    entry = entry,
                                    editMode = editMode,
                                    onClick = {
                                        when (entry.kind) {
                                            "route" -> entry.refId?.let { id ->
                                                viewModel.onRouteSelected(RouteSummary(RouteId(id), entry.name))
                                            }
                                            "stop" -> entry.refId?.let(onNavigateStop)
                                            "query" -> viewModel.onQueryChange(entry.name)
                                        }
                                    },
                                    onLongClick = { editMode = true },
                                    onDelete = { viewModel.deleteHistory(entry) },
                                )
                            }
                        }
                        if (!editMode && state.history.size > 4) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { expanded = !expanded }) {
                                    Text(
                                        stringResource(
                                            if (expanded) R.string.search_collapse else R.string.search_expand,
                                        ),
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
            items(state.results, key = { it.id.raw }) { route ->
                Card(
                    onClick = { viewModel.onRouteSelected(route) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("search/result"),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(route.name, style = MaterialTheme.typography.titleMedium)
                        route.longName?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryChip(
    entry: HistoryEntry,
    editMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val leading: (@Composable () -> Unit)? = when (entry.kind) {
        "route" -> {
            { Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) }
        }
        "stop" -> {
            { Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) }
        }
        else -> null
    }
    val trailing: (@Composable () -> Unit)? = if (editMode) {
        {
            IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    } else null

    AssistChip(
        onClick = { if (!editMode) onClick() else onLongClick() },
        label = { Text(entry.name, maxLines = 1) },
        leadingIcon = leading,
        trailingIcon = trailing,
        modifier = Modifier.combinedClickable(
            onClick = { if (!editMode) onClick() },
            onLongClick = onLongClick,
        ),
    )
}
