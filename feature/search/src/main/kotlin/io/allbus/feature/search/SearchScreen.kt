package io.allbus.feature.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.model.RouteSummary

/**
 * 搜索屏:防抖过滤目录 + 历史(docs/architecture.md §12)。
 */
@Composable
fun SearchScreen(
    onNavigateRoute: (RouteSummary) -> Unit,
    viewModel: SearchViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.events.collect { e ->
            when (e) {
                is SearchEvent.NavigateRoute -> onNavigateRoute(e.route)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("search/input"),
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
                item {
                    Text(
                        stringResource(R.string.search_history),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                items(state.history, key = { it.kind + (it.refId ?: it.name) }) { entry ->
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(Modifier.padding(12.dp)) {
                            Text(entry.name, Modifier.weight(1f))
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
            items(state.results, key = { it.id.raw }) { route ->
                Card(
                    onClick = { viewModel.onRouteSelected(route) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("search/result"),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(route.name, style = MaterialTheme.typography.titleMedium)
                        route.longName?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
