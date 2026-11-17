package io.allbus.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.alerting.startArrivalAlertService
import io.allbus.core.alerting.stopArrivalAlertService
import io.allbus.core.backend.BackendState
import io.allbus.core.database.AlertRuleEntity

/** 设置屏:后端管理 + 到站提醒规则(docs/architecture.md §10/§12)。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    val requestNotificationsIfNeeded = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 有启用规则时保持前台 Service(细轮询);全部停用/删除后停止。
    LaunchedEffect(state.alertRules.any { it.enabled }) {
        if (state.alertRules.any { it.enabled }) startArrivalAlertService(context)
        else stopArrivalAlertService(context)
    }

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

            item {
                Text(
                    stringResource(R.string.settings_alerts_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
            item {
                AlertRuleEditor(
                    onAdd = { stopId, routeId, lead ->
                        requestNotificationsIfNeeded()
                        viewModel.addAlertRule(stopId, routeId, lead)
                    },
                )
            }
            items(state.alertRules, key = { it.id }) { rule ->
                AlertRuleCard(
                    rule = rule,
                    onEnabledChange = { enabled -> viewModel.setAlertEnabled(rule, enabled) },
                    onDelete = { viewModel.deleteAlertRule(rule) },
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

@Composable
private fun AlertRuleEditor(onAdd: (String, String?, Int) -> Unit) {
    var stopId by remember { mutableStateOf("") }
    var routeId by remember { mutableStateOf("") }
    var lead by remember { mutableStateOf("5") }
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = stopId,
                onValueChange = { stopId = it },
                label = { Text(stringResource(R.string.settings_alert_stop)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("settings/alert-stop"),
            )
            OutlinedTextField(
                value = routeId,
                onValueChange = { routeId = it },
                label = { Text(stringResource(R.string.settings_alert_route)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = lead,
                onValueChange = { lead = it.filter(Char::isDigit) },
                label = { Text(stringResource(R.string.settings_alert_lead)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    onAdd(stopId, routeId.ifBlank { null }, lead.toIntOrNull() ?: 0)
                    stopId = ""
                    routeId = ""
                },
                enabled = stopId.isNotBlank() && (lead.toIntOrNull() ?: 0) > 0,
                modifier = Modifier.padding(top = 8.dp).testTag("settings/alert-add"),
            ) {
                Text(stringResource(R.string.settings_alert_add))
            }
        }
    }
}

@Composable
private fun AlertRuleCard(
    rule: AlertRuleEntity,
    onEnabledChange: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.settings_alert_rule, rule.stopId, rule.leadMinutes),
                    style = MaterialTheme.typography.bodyLarge,
                )
                rule.routeId?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(checked = rule.enabled, onCheckedChange = onEnabledChange)
            TextButton(onClick = onDelete) { Text(stringResource(R.string.settings_alert_delete)) }
        }
    }
}