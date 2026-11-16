package io.allbus.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.backend.BackendState
import io.allbus.core.model.Capability

/** 设置屏:后端管理(启停/切换/能力展示)docs/architecture.md §12。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { CenterAlignedTopAppBar(title = { Text(stringResource(R.string.settings_title)) }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            item {
                Text(stringResource(R.string.settings_backends), style = MaterialTheme.typography.titleMedium)
            }
            items(state.backends, key = { it::class.simpleName + (it as? BackendState.Active)?.manifest?.id?.raw }) { item ->
                BackendCard(
                    item = item,
                    active = when (item) {
                        is BackendState.Active -> item.manifest.id.raw == state.activeId
                        is BackendState.Disabled -> false
                    },
                    onActivate = { item.let { if (it is BackendState.Active) viewModel.activate(it.manifest.id.raw) } },
                )
            }
        }
    }
}

@Composable
private fun BackendCard(item: BackendState, active: Boolean, onActivate: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            when (item) {
                is BackendState.Active -> {
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(item.manifest.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${item.manifest.id.raw} · v${item.manifest.version} · engine=${item.manifest.engine.name.lowercase()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilterChip(
                            selected = active,
                            onClick = onActivate,
                            label = {
                                Text(
                                    if (active) stringResource(R.string.settings_active)
                                    else stringResource(R.string.settings_activate),
                                )
                            },
                        )
                    }
                    Text(
                        stringResource(R.string.settings_capabilities) + ": " +
                            item.granted.joinToString(", ") { it.wireName },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (item.manifest.netAllowlist.isNotEmpty()) {
                        Text(
                            stringResource(R.string.settings_net_allowlist) + ": " +
                                item.manifest.netAllowlist.joinToString(", "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                is BackendState.Disabled -> {
                    Text(item.id.raw, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.settings_backend_disabled) + ": " + item.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
