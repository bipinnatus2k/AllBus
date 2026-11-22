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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.SupportingPaneScaffold
import androidx.compose.material3.adaptive.layout.SupportingPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.SupportingPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculateThreePaneScaffoldValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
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
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.database.AlertRuleEntity

/** 设置分类: 窄窗口为入口页, 宽窗口为主面板列表。 */
private enum class SettingsSection(val titleRes: Int) {
    Backends(R.string.settings_backends),
    Plugins(R.string.settings_plugins_title),
    Alerts(R.string.settings_alerts_title),
}

/** 子页面板滚动内容留白;底部让开悬浮底栏。 */
private val PaneContentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 88.dp)

/** 分类列表面板留白;选中项带圆角高亮,故左右略窄。 */
private val CategoriesContentPadding =
    PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 88.dp)

/**
 * 双栏宽度分配:SupportingPaneScaffold 把剩余宽度都给主面板,
 * 故按比例指定,避免分类列表过宽、子页内容被挤在默认 360dp。
 */
private const val MAIN_PANE_WIDTH_PROPORTION = 0.35f
private const val SUPPORTING_PANE_WIDTH_PROPORTION = 0.65f

/**
 * 设置屏:SupportingPaneScaffold 主面板 = 分类入口, 支撑面板 = 各子页。
 *
 * 宽度足够时两栏并排(列表选中项高亮),窄窗口下支撑面板顶替主面板,
 * 顶栏切换为子页标题 + 返回键(docs/architecture.md §10/§12)。
 */
@Suppress("LongMethod") // 屏级装配:分类/子页/顶栏/事件收集集中表达,拆分只增加跳转成本
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    onNavigateToAbout: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var section by rememberSaveable { mutableStateOf<SettingsSection?>(null) }

    val installPluginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::installPlugin) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val resources = LocalResources.current
    LaunchedEffect(resources) {
        viewModel.events.collect { event ->
            val text = when (event) {
                is SettingsEvent.PluginInstalled ->
                    resources.getString(R.string.settings_install_success, event.id)
                is SettingsEvent.PluginInstallFailed ->
                    resources.getString(R.string.settings_install_failed, event.reason)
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

    BackHandler(enabled = section != null) { section = null }

    // 官方 directive:窄/中等宽度单栏,扩展宽度(≥840dp)双栏。
    // 高窗口默认允许支撑面板垂直 reflow;本屏只要左右分栏,避免空占位面板堆到列表下方。
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val directive = remember(adaptiveInfo) {
        calculatePaneScaffoldDirective(adaptiveInfo).copy(maxVerticalPartitions = 1)
    }
    val adaptStrategies = remember { SupportingPaneScaffoldDefaults.adaptStrategies() }
    val scaffoldValue = remember(directive, adaptStrategies, section) {
        calculateThreePaneScaffoldValue(
            maxHorizontalPartitions = directive.maxHorizontalPartitions,
            maxVerticalPartitions = directive.maxVerticalPartitions,
            adaptStrategies = adaptStrategies,
            currentDestination = section?.let {
                ThreePaneScaffoldDestinationItem(SupportingPaneScaffoldRole.Supporting, it)
            },
        )
    }
    val selected = section
    val mainPaneHidden =
        scaffoldValue[SupportingPaneScaffoldRole.Main] == PaneAdaptedValue.Hidden
    // 主面板被支撑面板顶替 = 单栏子页态:顶栏显示子页标题 + 返回。
    val openSection = selected?.takeIf { mainPaneHidden }
    val topBarTitle = if (openSection != null) {
        stringResource(openSection.titleRes)
    } else {
        stringResource(R.string.settings_title)
    }
    val navIcon: (@Composable () -> Unit)? = if (openSection != null) {
        {
            IconButton(onClick = { section = null }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
        }
    } else {
        null
    }
    // 统一顶栏(Scaffold 移入屏内):单栏子页态显示子页标题 + 返回,双栏只显示「设置」。
    AppScaffold(
        modifier = modifier,
        title = topBarTitle,
        navigationIcon = { navIcon?.invoke() },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            SupportingPaneScaffold(
                directive = directive,
                value = scaffoldValue,
                mainPane = {
                    AnimatedPane(modifier = Modifier.preferredWidth(MAIN_PANE_WIDTH_PROPORTION)) {
                        SettingsCategoriesPane(
                            selected = selected,
                            onSelect = { section = it },
                            onOpenAbout = onNavigateToAbout,
                        )
                    }
                },
                supportingPane = {
                    AnimatedPane(modifier = Modifier.preferredWidth(SUPPORTING_PANE_WIDTH_PROPORTION)) {
                        Column(Modifier.fillMaxSize()) {
                            // 双栏时顶栏只写「设置」,子页在此自报标题;单栏由顶栏承担。
                            if (selected != null && !mainPaneHidden) {
                                Text(
                                    text = stringResource(selected.titleRes),
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(
                                        start = 16.dp,
                                        top = 12.dp,
                                        end = 16.dp,
                                        bottom = 4.dp,
                                    ),
                                )
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when (selected) {
                                    null -> SettingsSectionPlaceholder()
                                    SettingsSection.Backends -> BackendsPane(
                                        backends = state.backends,
                                        activeId = state.activeId,
                                        configs = state.configs,
                                        onActivate = viewModel::activate,
                                        onSaveConfig = viewModel::saveConfig,
                                        onRetry = viewModel::reloadBackends,
                                    )
                                    SettingsSection.Plugins -> PluginsPane(
                                        pluginToggles = state.pluginToggles,
                                        onEnabledChange = viewModel::setPluginEnabled,
                                        onInstallClick = {
                                            installPluginLauncher.launch(
                                                arrayOf(
                                                    "application/zip",
                                                    "application/x-zip-compressed",
                                                    "application/octet-stream",
                                                    "*/*",
                                                ),
                                            )
                                        },
                                    )
                                    SettingsSection.Alerts -> AlertsPane(
                                        rules = state.alertRules,
                                        onAdd = { stopId, routeId, lead ->
                                            requestNotificationsIfNeeded()
                                            viewModel.addAlertRule(stopId, routeId, lead)
                                        },
                                        onEnabledChange = viewModel::setAlertEnabled,
                                        onDelete = viewModel::deleteAlertRule,
                                    )
                                }
                            }
                        }
                    }
                },
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun SettingsCategoriesPane(
    selected: SettingsSection?,
    onSelect: (SettingsSection) -> Unit,
    onOpenAbout: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = CategoriesContentPadding,
    ) {
        items(SettingsSection.entries, key = { it.name }, contentType = { "section" }) { section ->
            SettingsCategoryItem(
                title = stringResource(section.titleRes),
                selected = section == selected,
                onClick = { onSelect(section) },
            )
        }
        item {
            HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
            SettingsCategoryItem(
                title = stringResource(R.string.settings_about),
                selected = false,
                onClick = onOpenAbout,
            )
        }
    }
}

@Composable
private fun SettingsCategoryItem(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                Color.Transparent
            },
            headlineColor = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                Color.Unspecified
            },
            trailingIconColor = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                Color.Unspecified
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    )
}

@Composable
private fun SettingsSectionPlaceholder() {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.settings_select_section),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BackendsPane(
    backends: List<BackendState>,
    activeId: String?,
    configs: Map<String, Map<String, String>>,
    onActivate: (String) -> Unit,
    onSaveConfig: (BackendManifest, Map<String, String>) -> Unit,
    onRetry: () -> Unit,
) {
    // 配置草稿提升到面板级:卡片滚出视口或被重组时不再丢未保存输入。
    val drafts = remember { mutableStateMapOf<String, Map<String, String>>() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaneContentPadding) {
        items(
            backends,
            key = { item ->
                when (item) {
                    is BackendState.Active -> "active:${item.manifest.id.raw}"
                    is BackendState.Disabled -> "disabled:${item.id.raw}"
                }
            },
            contentType = { "backend" },
        ) { item ->
            val backendId = (item as? BackendState.Active)?.manifest?.id?.raw
            val saved = backendId?.let { configs[it] }.orEmpty()
            val values = backendId?.let { drafts[it] } ?: saved
            BackendCard(
                item = item,
                active = when (item) {
                    is BackendState.Active -> item.manifest.id.raw == activeId
                    is BackendState.Disabled -> false
                },
                configValues = values,
                onConfigValueChange = { key, value ->
                    if (backendId != null) drafts[backendId] = values + (key to value)
                },
                onActivate = { if (item is BackendState.Active) onActivate(item.manifest.id.raw) },
                onSaveConfig = onSaveConfig,
                onRetry = onRetry,
            )
        }
    }
}

@Composable
private fun PluginsPane(
    pluginToggles: List<PluginToggle>,
    onEnabledChange: (String, Boolean) -> Unit,
    onInstallClick: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaneContentPadding) {
        items(pluginToggles, key = { "plugin:${it.id}" }, contentType = { "plugin" }) { toggle ->
            PluginToggleCard(
                toggle = toggle,
                onEnabledChange = { enabled -> onEnabledChange(toggle.id, enabled) },
            )
        }
        item {
            Button(
                onClick = onInstallClick,
                modifier = Modifier.padding(top = 8.dp).testTag("settings/install-plugin"),
            ) {
                Text(stringResource(R.string.settings_install_plugin))
            }
        }
    }
}

@Composable
private fun AlertsPane(
    rules: List<AlertRuleEntity>,
    onAdd: (String, String?, Int) -> Unit,
    onEnabledChange: (AlertRuleEntity, Boolean) -> Unit,
    onDelete: (AlertRuleEntity) -> Unit,
) {
    // 编辑器输入提升到面板级:滚出视口不丢草稿。
    var stopId by remember { mutableStateOf("") }
    var routeId by remember { mutableStateOf("") }
    var lead by remember { mutableStateOf("5") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaneContentPadding) {
        item(key = "alert-editor") {
            AlertRuleEditor(
                stopId = stopId,
                routeId = routeId,
                lead = lead,
                onStopIdChange = { stopId = it },
                onRouteIdChange = { routeId = it },
                onLeadChange = { lead = it.filter(Char::isDigit) },
                onAdd = {
                    onAdd(stopId, routeId.ifBlank { null }, lead.toIntOrNull() ?: 0)
                    stopId = ""
                    routeId = ""
                },
            )
        }
        items(rules, key = { it.id }, contentType = { "alert-rule" }) { rule ->
            AlertRuleCard(
                rule = rule,
                onEnabledChange = { enabled -> onEnabledChange(rule, enabled) },
                onDelete = { onDelete(rule) },
            )
        }
    }
}

@Suppress("LongMethod") // 后端配置卡:表单字段与密钥输入的可读线性展开
@Composable
private fun BackendCard(
    item: BackendState,
    active: Boolean,
    configValues: Map<String, String>,
    onConfigValueChange: (String, String) -> Unit,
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
                                    if (active) {
                                        stringResource(R.string.settings_active)
                                    } else {
                                        stringResource(R.string.settings_activate)
                                    },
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
                        Text(
                            stringResource(R.string.settings_config_title),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        item.manifest.settings.forEach { spec ->
                            SettingField(
                                spec = spec,
                                value = configValues[spec.key] ?: spec.default.orEmpty(),
                                onValueChange = { value -> onConfigValueChange(spec.key, value) },
                            )
                        }
                        Button(
                            onClick = { onSaveConfig(item.manifest, configValues) },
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
private fun AlertRuleEditor(
    stopId: String,
    routeId: String,
    lead: String,
    onStopIdChange: (String) -> Unit,
    onRouteIdChange: (String) -> Unit,
    onLeadChange: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = stopId,
                onValueChange = onStopIdChange,
                label = { Text(stringResource(R.string.settings_alert_stop)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("settings/alert-stop"),
            )
            OutlinedTextField(
                value = routeId,
                onValueChange = onRouteIdChange,
                label = { Text(stringResource(R.string.settings_alert_route)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = lead,
                onValueChange = onLeadChange,
                label = { Text(stringResource(R.string.settings_alert_lead)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = onAdd,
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
