package io.allbus.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.alerting.AlertMonitorWorker
import io.allbus.core.alerting.startArrivalAlertService
import io.allbus.core.alerting.stopArrivalAlertService
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendPreparation
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.SettingKind
import io.allbus.core.backend.SettingSpec
import io.allbus.core.database.AlertRuleEntity

private enum class SettingsPage { Main, Backends, Plugins, Alerts }

/** 设置屏: 多级样式入口, 底部导航至关于页(docs/architecture.md §10/§12)。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateToAbout: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var page by rememberSaveable { mutableStateOf(SettingsPage.Main) }

    val installPluginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::installPlugin) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            val text = when (event) {
                is SettingsEvent.PluginInstalled ->
                    context.getString(R.string.settings_install_success, event.id)
                is SettingsEvent.PluginInstallFailed ->
                    context.getString(R.string.settings_install_failed, event.reason)
            }
            snackbarHostState.showSnackbar(text)
        }
    }

    val requestNotificationsIfNeeded = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 空闲期走 15 分钟 WorkManager 粗轮询;窗口内有车时由 Worker 拉起前台 Service。
    LaunchedEffect(state.alertRules.any { it.enabled }) {
        if (state.alertRules.any { it.enabled }) {
            AlertMonitorWorker.schedule(context)
            startArrivalAlertService(context)
        } else {
            AlertMonitorWorker.cancel(context)
            stopArrivalAlertService(context)
        }
    }

    BackHandler(enabled = page != SettingsPage.Main) { page = SettingsPage.Main }

    val topBarTitle = when (page) {
        SettingsPage.Main -> stringResource(R.string.settings_title)
        SettingsPage.Backends -> stringResource(R.string.settings_backends)
        SettingsPage.Plugins -> stringResource(R.string.settings_plugins_title)
        SettingsPage.Alerts -> stringResource(R.string.settings_alerts_title)
    }
    val navIcon: (@Composable () -> Unit)? = if (page != SettingsPage.Main) {
        {
            IconButton(onClick = { page = SettingsPage.Main }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
        }
    } else null
    ProvideTopBarConfig(TopBarConfig(title = topBarTitle, navigationIcon = navIcon))

    Box(Modifier.fillMaxSize()) {
        when (page) {
            SettingsPage.Main -> SettingsMainPage(
                onOpenBackends = { page = SettingsPage.Backends },
                onOpenPlugins = { page = SettingsPage.Plugins },
                onOpenAlerts = { page = SettingsPage.Alerts },
                onNavigateToAbout = onNavigateToAbout,
            )
            SettingsPage.Backends -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                items(
                    state.backends,
                    key = { item ->
                        when (item) {
                            is BackendState.Active -> "active:${item.manifest.id.raw}"
                            is BackendState.Disabled -> "disabled:${item.id.raw}"
                        }
                    },
                ) { item ->
                    BackendCard(
                        item = item,
                        active = when (item) {
                            is BackendState.Active -> item.manifest.id.raw == state.activeId
                            is BackendState.Disabled -> false
                        },
                        configValues = (item as? BackendState.Active)
                            ?.let { state.configs[it.manifest.id.raw] }
                            .orEmpty(),
                        onActivate = { if (item is BackendState.Active) viewModel.activate(item.manifest.id.raw) },
                        onSaveConfig = viewModel::saveConfig,
                        onRetry = viewModel::reloadBackends,
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
            SettingsPage.Plugins -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                items(state.pluginToggles, key = { "plugin:${it.id}" }) { toggle ->
                    PluginToggleCard(
                        toggle = toggle,
                        onEnabledChange = { enabled -> viewModel.setPluginEnabled(toggle.id, enabled) },
                    )
                }
                item {
                    Button(
                        onClick = {
                            installPluginLauncher.launch(
                                arrayOf(
                                    "application/zip",
                                    "application/x-zip-compressed",
                                    "application/octet-stream",
                                    "*/*",
                                ),
                            )
                        },
                        modifier = Modifier.padding(top = 8.dp).testTag("settings/install-plugin"),
                    ) {
                        Text(stringResource(R.string.settings_install_plugin))
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
            SettingsPage.Alerts -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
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
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun SettingsMainPage(
    onOpenBackends: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenAlerts: () -> Unit,
    onNavigateToAbout: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        SettingsCategoryItem(
            title = stringResource(R.string.settings_backends),
            onClick = onOpenBackends,
        )
        SettingsCategoryItem(
            title = stringResource(R.string.settings_plugins_title),
            onClick = onOpenPlugins,
        )
        SettingsCategoryItem(
            title = stringResource(R.string.settings_alerts_title),
            onClick = onOpenAlerts,
        )
//        Spacer(Modifier.weight(1f))
//        HorizontalDivider()
        SettingsCategoryItem(
            title = stringResource(R.string.settings_about),
            onClick = onNavigateToAbout,
        )
    }
}

@Composable
private fun SettingsCategoryItem(title: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
            )
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    )
}

@Composable
private fun BackendCard(
    item: BackendState,
    active: Boolean,
    configValues: Map<String, String>,
    onActivate: () -> Unit,
    onSaveConfig: (BackendManifest, Map<String, String>) -> Unit,
    onRetry: () -> Unit,
) {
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
                    // 原生协议族准备态(GTFS 摄入/下载,docs/gtfs-native.md §8/§6.1)
                    item.preparation?.let { prep ->
                        val label = when (prep) {
                            is BackendPreparation.Downloading ->
                                stringResource(
                                    R.string.settings_prep_downloading,
                                    formatBytes(prep.bytesSoFar) + (prep.bytesTotal?.let { " / ${formatBytes(it)}" } ?: ""),
                                )
                            is BackendPreparation.Parsing ->
                                stringResource(R.string.settings_prep_parsing, prep.phase)
                            is BackendPreparation.Ready -> prep.stats
                            is BackendPreparation.Refreshing -> stringResource(R.string.settings_prep_refreshing)
                            is BackendPreparation.Failed ->
                                stringResource(R.string.settings_prep_failed, prep.reason)
                        }
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (prep is BackendPreparation.Failed) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (prep is BackendPreparation.Failed && prep.retryable) {
                            TextButton(onClick = onRetry) { Text(stringResource(R.string.settings_prep_retry)) }
                        }
                    }
                    if (item.manifest.settings.isNotEmpty()) {
                        var local by remember(item.manifest.id.raw, configValues) {
                            mutableStateOf(configValues)
                        }
                        Text(
                            stringResource(R.string.settings_config_title),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        item.manifest.settings.forEach { spec ->
                            SettingField(
                                spec = spec,
                                value = local[spec.key] ?: spec.default.orEmpty(),
                                onValueChange = { value -> local = local + (spec.key to value) },
                            )
                        }
                        Button(
                            onClick = { onSaveConfig(item.manifest, local) },
                            modifier = Modifier.padding(top = 8.dp).testTag("settings/config-save"),
                        ) {
                            Text(stringResource(R.string.settings_save_config))
                        }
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
private fun PluginToggleCard(toggle: PluginToggle, onEnabledChange: (Boolean) -> Unit) {
    val cd = stringResource(R.string.settings_plugin_toggle, toggle.id)
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(toggle.id, style = MaterialTheme.typography.bodyLarge)
            }
            Switch(
                checked = toggle.enabled,
                onCheckedChange = onEnabledChange,
                modifier = Modifier
                    .testTag("settings/plugin-toggle")
                    .semantics { contentDescription = cd },
            )
        }
    }
}

@Composable
private fun SettingField(spec: SettingSpec, value: String, onValueChange: (String) -> Unit) {
    when (spec.kind) {
        SettingKind.TOGGLE -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(spec.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = value.toBoolean(), onCheckedChange = { onValueChange(it.toString()) })
        }
        SettingKind.SECRET, SettingKind.PASSWORD -> OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(spec.title) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        SettingKind.ENDPOINT, SettingKind.TEXT -> OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(spec.title + if (spec.required) " *" else "") },
            singleLine = true,
            keyboardOptions = if (spec.kind == SettingKind.ENDPOINT) {
                KeyboardOptions(keyboardType = KeyboardType.Uri)
            } else {
                KeyboardOptions.Default
            },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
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
            val toggleCd = stringResource(R.string.settings_alert_toggle, rule.stopId)
            Switch(
                checked = rule.enabled,
                onCheckedChange = onEnabledChange,
                modifier = Modifier.semantics { contentDescription = toggleCd },
            )
            TextButton(onClick = onDelete) { Text(stringResource(R.string.settings_alert_delete)) }
        }
    }
}

/** 准备态进度的人类可读字节数。 */
private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
