package io.allbus.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.alerting.AlertRule
import io.allbus.core.alerting.AlightTriggerMode
import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendPreparation
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CITY_AUTO
import io.allbus.core.backend.CoverageSource
import io.allbus.core.backend.SettingKind
import io.allbus.core.backend.SettingSpec
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.data.CityDirectory
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.CityInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.theme.MochiTheme

/** 设置分类: 窄窗口为入口页, 宽窗口为主面板列表。 */
private enum class SettingsSection(val titleRes: Int) {
    Backends(R.string.settings_backends),
    Plugins(R.string.settings_plugins_title),
    Alerts(R.string.settings_alerts_title),
}

/** 子页面板滚动内容留白;底部让开悬浮底栏。 */
private val PaneContentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 88.dp)

/** 分类列表面板留白;分类卡自带容器,故左右略窄。 */
private val CategoriesContentPadding =
    PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 88.dp)

/**
 * 双栏宽度分配:SupportingPaneScaffold 把剩余宽度都给主面板,
 * 故按比例指定,避免分类列表过宽、子页内容被挤在默认 360dp。
 */
private const val MAIN_PANE_WIDTH_PROPORTION = 0.35f
private const val SUPPORTING_PANE_WIDTH_PROPORTION = 0.65f

/** 分组卡之间的间距(§5.1 间距节奏;LazyColumn spacedBy 的值须同步给 mochiListSection)。 */
private val PaneItemSpacing = 12.dp

/** 卡内自由文本(准备态/禁用原因等)与卡边缘的留白,取库内行边距常量。 */
private val CardTextPadding = PaddingValues(horizontal = MochiListDefaults.RowPadding, vertical = 8.dp)

/**
 * 设置屏:SupportingPaneScaffold 主面板 = 分类入口, 支撑面板 = 各子页。
 *
 * 宽度足够时两栏并排(列表选中项高亮),窄窗口下支撑面板顶替主面板,
 * 顶栏切换为子页标题 + 返回键(docs/architecture.md §10/§12)。
 * 液态玻璃迁移(§四 #19):Card×10/ListItem/Switch/OutlinedTextField/FilterChip/SnackbarHost
 * 全量迁到 MochiListCard/MochiListRow/MochiSwitch/MochiListTextFieldRow/MochiChip/MochiToastHost;
 * SupportingPaneScaffold 双栏骨架保留 M3 adaptive。
 */
@Suppress("LongMethod") // 屏级装配:分类/子页/顶栏/事件收集集中表达,拆分只增加跳转成本
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    onNavigateToAbout: () -> Unit = {},
    onNavigateToAppearance: () -> Unit = {},
    onNavigateToNotification: () -> Unit = {},
    onNavigateToAlightAlert: () -> Unit = {},
    onNavigateToCommuteTasks: () -> Unit = {},
    onNavigateUp: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val toastState = rememberMochiToastState()
    var section by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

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
                SettingsEvent.CacheCleared ->
                    resources.getString(R.string.settings_clear_cache_done)
            }
            toastState.show(text)
        }
    }

    // 缓存大小在 IO 线程测量后回填(组合期不读文件系统;失败按 0 计,不崩溃)。
    LaunchedEffect(context) {
        val size = withContext(Dispatchers.IO) { directorySizeBytes(context.cacheDir) }
        viewModel.reportCacheSize(size)
    }

    val requestNotificationsIfNeeded = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 调度对账已上收 :core:alerting 的 AlertScheduleCoordinator(规则变更即生效,工单 12),
    // 这里不再负责 WorkManager/前台 Service 的启停。

    // 单栏子页打开时先关子页;其余交外层 onNavigateUp(设置页被压栈进入时返回)。
    BackHandler(enabled = section != null) { section = null }
    if (onNavigateUp != null) {
        BackHandler { onNavigateUp() }
    }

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
    val navIcon: (@Composable () -> Unit)? = when {
        openSection != null -> {
            {
                MochiBarIconButton(onClick = { section = null }) {
                    MochiIonicon(name = "chevron-back", contentDescription = null)
                }
            }
        }
        onNavigateUp != null -> {
            {
                MochiBarIconButton(onClick = onNavigateUp) {
                    MochiIonicon(name = "chevron-back", contentDescription = null)
                }
            }
        }
        else -> null
    }
    // 统一顶栏(Scaffold 移入屏内):单栏子页态显示子页标题 + 返回,双栏只显示「设置」。
    AppScaffold(
        modifier = modifier,
        title = topBarTitle,
        navigationIcon = { navIcon?.invoke() },
    ) {
        Box(Modifier.fillMaxSize()) {
            SupportingPaneScaffold(
                directive = directive,
                value = scaffoldValue,
                mainPane = {
                    AnimatedPane(modifier = Modifier.preferredWidth(MAIN_PANE_WIDTH_PROPORTION)) {
                        SettingsHomePane(
                            state = state,
                            onSelectSection = { section = it },
                            onOpenAppearance = onNavigateToAppearance,
                            onOpenNotification = onNavigateToNotification,
                            onOpenAlightAlert = onNavigateToAlightAlert,
                            onOpenCommuteTasks = onNavigateToCommuteTasks,
                            onOpenAbout = onNavigateToAbout,
                            onToggleShowMap = { enabled ->
                                scope.launch { viewModel.setShowMapEnabled(enabled) }
                            },
                            onToggleWifiOnly = viewModel::setWifiOnlyDownloadEnabled,
                            onClearCache = { viewModel.clearCache(context.cacheDir) },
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
                                    style = MochiTheme.textStyles.titleLarge,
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
                                        cityDirectories = state.cityDirectories,
                                        autoCities = state.autoCities,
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
            MochiToastHost(
                state = toastState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
@Suppress("LongMethod") // 分组装配集中表达,拆分只增加跳转成本(与 SettingsScreen 同口径)
private fun SettingsHomePane(
    state: SettingsUiState,
    onSelectSection: (SettingsSection) -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenNotification: () -> Unit,
    onOpenAlightAlert: () -> Unit,
    onOpenCommuteTasks: () -> Unit,
    onOpenAbout: () -> Unit,
    onToggleShowMap: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onClearCache: () -> Unit,
) {
    val appearance = state.appearance
    val notification = state.notification
    val dataPrivacy = state.dataPrivacy
    // mochiListSection 非组合上下文,header 字符串先在外面解析(库内既有写法)。
    val appearanceHeader = stringResource(R.string.settings_group_appearance)
    val notificationHeader = stringResource(R.string.settings_group_notification)
    val dataHeader = stringResource(R.string.settings_group_data)
    val advancedHeader = stringResource(R.string.settings_group_advanced)
    val aboutHeader = stringResource(R.string.settings_group_about)
    CompositionLocalProvider(LocalMochiListItemSpacing provides PaneItemSpacing) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = CategoriesContentPadding,
            verticalArrangement = Arrangement.spacedBy(PaneItemSpacing),
        ) {
            // ── 外观与地图 ──
            mochiListSection(
                key = "appearance-map",
                header = appearanceHeader,
            ) {
                item(key = "appearance") {
                    SettingsValueRow(
                        title = stringResource(R.string.settings_appearance_row),
                        value = stringResource(backgroundModeLabelRes(appearance.backgroundMode)),
                        testTagValue = "settings/appearance-row",
                        onClick = onOpenAppearance,
                    )
                }
                item(key = "map") {
                    SettingsToggleRow(
                        title = stringResource(R.string.settings_map_row),
                        checked = appearance.showMapEnabled,
                        onCheckedChange = onToggleShowMap,
                        // 地图行直接开关(只存值),无独立地图页。
                        testTag = "settings/map-row",
                    )
                }
                item(key = "region") {
                    SettingsValueRow(
                        title = stringResource(R.string.settings_region_row),
                        value = currentCityLabel(state),
                        testTagValue = "settings/region-row",
                        onClick = { onSelectSection(SettingsSection.Backends) },
                    )
                }
            }

            // ── 通知 ──
            mochiListSection(
                key = "notification",
                header = notificationHeader,
            ) {
                item(key = "notification-row") {
                    SettingsValueRow(
                        title = stringResource(R.string.settings_notification_row),
                        value = stringResource(
                            R.string.settings_notification_count,
                            enabledNotificationCount(notification),
                        ),
                        testTagValue = "settings/notification-row",
                        onClick = onOpenNotification,
                    )
                }
                item(key = "alight-row") {
                    // 工单 13:最新一条 ACTIVE 的提醒方式/阈值;无 ACTIVE 显示「未开启」。
                    val summary = alightAlertSummary(state.alightAlert)
                    val value = when (summary?.mode) {
                        AlightTriggerMode.STOPS -> stringResource(
                            R.string.settings_alight_value,
                            summary.stopThreshold,
                        )
                        AlightTriggerMode.TIME -> stringResource(
                            R.string.settings_alight_value_minutes,
                            summary.minuteThreshold,
                        )
                        AlightTriggerMode.EITHER -> stringResource(
                            R.string.settings_alight_value_either,
                            summary.stopThreshold,
                            summary.minuteThreshold,
                        )
                        null -> stringResource(R.string.settings_alight_empty)
                    }
                    SettingsValueRow(
                        title = stringResource(R.string.settings_alight_row),
                        value = value,
                        testTagValue = "settings/alight-row",
                        onClick = onOpenAlightAlert,
                    )
                }
                item(key = "commute-row") {
                    // 工单 14:第一条启用任务的「重复 + HH:mm」;无启用任务显示「未开启」。
                    val summary = commuteSummary(state.commuteTask)
                    val summaryText = summary?.let {
                        val repeatLabel = stringResource(
                            when (it.repeat) {
                                io.allbus.core.alerting.CommuteRepeat.DAILY ->
                                    R.string.settings_commute_daily
                                io.allbus.core.alerting.CommuteRepeat.WEEKDAYS ->
                                    R.string.settings_commute_weekdays
                                io.allbus.core.alerting.CommuteRepeat.ONCE ->
                                    R.string.settings_commute_once
                            },
                        )
                        stringResource(R.string.settings_commute_weekdays_time, repeatLabel, it.time)
                    }
                    SettingsValueRow(
                        title = stringResource(R.string.settings_commute_row),
                        value = summaryText ?: stringResource(R.string.settings_commute_empty),
                        testTagValue = "settings/commute-row",
                        onClick = onOpenCommuteTasks,
                    )
                }
            }

            // ── 数据与隐私 ──
            mochiListSection(
                key = "data-privacy",
                header = dataHeader,
            ) {
                item(key = "clear-cache") {
                    SettingsValueRow(
                        title = stringResource(R.string.settings_clear_cache_row),
                        value = formatCacheSize(dataPrivacy.cacheSizeBytes),
                        testTagValue = "settings/clear-cache-row",
                        onClick = onClearCache,
                    )
                }
                item(key = "wifi-only") {
                    SettingsToggleRow(
                        title = stringResource(R.string.settings_wifi_download_row),
                        checked = dataPrivacy.wifiOnlyDownloadEnabled,
                        onCheckedChange = onToggleWifiOnly,
                        // 仅 Wi-Fi 下载地图只存值(独立 DataStore),无地图下载功能。
                        testTag = "settings/wifi-only-row",
                    )
                }
            }

            // ── 高级(代码独有双栏面,方案 S6 保留数据源/插件/提醒三子页)──
            mochiListSection(
                key = "advanced",
                header = advancedHeader,
            ) {
                SettingsSection.entries.fastForEach { section ->
                    item(key = "section-${section.name}") {
                        MochiListRow(
                            title = stringResource(section.titleRes),
                            onClick = { onSelectSection(section) },
                            chevron = true,
                        )
                    }
                }
            }

            // ── 关于 ──
            mochiListSection(
                key = "about",
                header = aboutHeader,
            ) {
                item(key = "about-row") {
                    MochiListRow(
                        title = stringResource(R.string.settings_about),
                        onClick = onOpenAbout,
                        chevron = true,
                    )
                }
            }
        }
    }
}

/** 设置页值行:标题 + 当前值(subtitle 呈现) + chevron。 */
@Composable
private fun SettingsValueRow(
    title: String,
    value: String,
    testTagValue: String,
    onClick: () -> Unit,
) {
    MochiListRow(
        title = title,
        subtitle = value,
        onClick = onClick,
        chevron = true,
        modifier = Modifier.testTag(testTagValue),
    )
}

/** 设置页开关行:标题 + 右侧开关(地图 / 仅 Wi-Fi 只存值)。 */
@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    MochiListRow(
        title = title,
        modifier = Modifier.testTag(testTag),
        trailing = {
            MochiSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag("$testTag-switch"),
            )
        },
    )
}

/** 当前城市行值:已存城市 id 在目录中查名;「自动」显示自动解析城市;查不到回退 id 原文。 */
@Composable
private fun currentCityLabel(state: SettingsUiState): String {
    val backendId = state.activeId ?: return stringResource(R.string.settings_city_auto)
    val directory = state.cityDirectories[backendId] as? CityDirectory.Ready
    val cities = directory?.cities.orEmpty()
    val autoCityId = state.autoCities[backendId]
    val autoCity = autoCityId?.let { id -> cities.firstOrNull { it.id == id } }
    val configCityId = state.configs[backendId]?.values?.firstOrNull { it.isNotBlank() && it != CITY_AUTO }
    val selected = cities.firstOrNull { it.id == configCityId }
    return when {
        selected != null -> cityLabel(selected)
        autoCity != null -> cityLabel(autoCity)
        !configCityId.isNullOrBlank() -> configCityId
        else -> stringResource(R.string.settings_city_auto)
    }
}

@Composable
private fun SettingsSectionPlaceholder() {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.settings_select_section),
            style = MochiTheme.textStyles.bodyLarge.copy(textAlign = TextAlign.Center),
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BackendsPane(
    backends: List<BackendState>,
    activeId: String?,
    configs: Map<String, Map<String, String>>,
    cityDirectories: Map<String, CityDirectory>,
    autoCities: Map<String, String>,
    onActivate: (String) -> Unit,
    onSaveConfig: (BackendManifest, Map<String, String>) -> Unit,
    onRetry: () -> Unit,
) {
    // 配置草稿提升到面板级:卡片滚出视口或被重组时不再丢未保存输入。
    val drafts = remember { mutableStateMapOf<String, Map<String, String>>() }
    CompositionLocalProvider(LocalMochiListItemSpacing provides PaneItemSpacing) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaneContentPadding,
            verticalArrangement = Arrangement.spacedBy(PaneItemSpacing),
        ) {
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
                    cityDirectory = backendId?.let { cityDirectories[it] },
                    autoCityId = backendId?.let { autoCities[it] },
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
}

@Composable
private fun PluginsPane(
    pluginToggles: List<PluginToggle>,
    onEnabledChange: (String, Boolean) -> Unit,
    onInstallClick: () -> Unit,
) {
    CompositionLocalProvider(LocalMochiListItemSpacing provides PaneItemSpacing) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaneContentPadding,
            verticalArrangement = Arrangement.spacedBy(PaneItemSpacing),
        ) {
            mochiListSection(key = "plugins") {
                rows(
                    pluginToggles,
                    key = { "plugin:${it.id}" },
                    contentType = { "plugin" },
                ) { toggle ->
                    val cd = stringResource(R.string.settings_plugin_toggle, toggle.id)
                    MochiListRow(
                        title = toggle.id,
                        trailing = {
                            MochiSwitch(
                                checked = toggle.enabled,
                                onCheckedChange = { enabled -> onEnabledChange(toggle.id, enabled) },
                                modifier = Modifier
                                    .testTag("settings/plugin-toggle")
                                    .semantics { contentDescription = cd },
                            )
                        },
                    )
                }
            }
            item(key = "install") {
                MochiButton(
                    onClick = onInstallClick,
                    modifier = Modifier.padding(top = 4.dp).testTag("settings/install-plugin"),
                ) {
                    Text(stringResource(R.string.settings_install_plugin))
                }
            }
        }
    }
}

@Composable
private fun AlertsPane(
    rules: List<AlertRule>,
    onAdd: (String, String?, Int) -> Unit,
    onEnabledChange: (AlertRule, Boolean) -> Unit,
    onDelete: (AlertRule) -> Unit,
) {
    // 编辑器输入提升到面板级:滚出视口不丢草稿。
    var stopId by remember { mutableStateOf("") }
    var routeId by remember { mutableStateOf("") }
    var lead by remember { mutableStateOf("5") }
    CompositionLocalProvider(LocalMochiListItemSpacing provides PaneItemSpacing) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaneContentPadding,
            verticalArrangement = Arrangement.spacedBy(PaneItemSpacing),
        ) {
            item(key = "alert-editor") {
                MochiListCard(Modifier.fillMaxWidth()) {
                    MochiListTextFieldRow(
                        value = stopId,
                        onValueChange = { stopId = it },
                        label = stringResource(R.string.settings_alert_stop),
                        modifier = Modifier.testTag("settings/alert-stop"),
                    )
                    MochiListTextFieldRow(
                        value = routeId,
                        onValueChange = { routeId = it },
                        label = stringResource(R.string.settings_alert_route),
                    )
                    MochiListTextFieldRow(
                        value = lead,
                        onValueChange = { lead = it.filter(Char::isDigit) },
                        label = stringResource(R.string.settings_alert_lead),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    MochiButton(
                        onClick = {
                            onAdd(stopId, routeId.ifBlank { null }, lead.toIntOrNull() ?: 0)
                            stopId = ""
                            routeId = ""
                        },
                        enabled = stopId.isNotBlank() && (lead.toIntOrNull() ?: 0) > 0,
                        modifier = Modifier
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
                            .testTag("settings/alert-add"),
                    ) {
                        Text(stringResource(R.string.settings_alert_add))
                    }
                }
            }
            mochiListSection(key = "rules") {
                rows(
                    rules,
                    key = { it.id },
                    contentType = { "alert-rule" },
                ) { rule ->
                    val toggleCd = stringResource(R.string.settings_alert_toggle, rule.stopId)
                    MochiListRow(
                        title = stringResource(R.string.settings_alert_rule, rule.stopId, rule.leadMinutes),
                        subtitle = rule.routeId,
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MochiSwitch(
                                    checked = rule.enabled,
                                    onCheckedChange = { enabled -> onEnabledChange(rule, enabled) },
                                    modifier = Modifier.semantics { contentDescription = toggleCd },
                                )
                                MochiButton(
                                    onClick = { onDelete(rule) },
                                    style = MochiButtonStyle.Text,
                                ) {
                                    Text(stringResource(R.string.settings_alert_delete))
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Suppress("LongMethod") // 后端配置卡:表单字段与密钥输入的可读线性展开
@Composable
private fun BackendCard(
    item: BackendState,
    active: Boolean,
    configValues: Map<String, String>,
    cityDirectory: CityDirectory?,
    autoCityId: String?,
    onConfigValueChange: (String, String) -> Unit,
    onActivate: () -> Unit,
    onSaveConfig: (BackendManifest, Map<String, String>) -> Unit,
    onRetry: () -> Unit,
) {
    MochiListCard(Modifier.fillMaxWidth()) {
        when (item) {
            is BackendState.Active -> {
                MochiListRow(
                    title = item.manifest.name,
                    subtitle = "${item.manifest.id.raw} · v${item.manifest.version} · engine=${item.manifest.engine.name.lowercase()}",
                    trailing = {
                        MochiChip(
                            label = if (active) {
                                stringResource(R.string.settings_active)
                            } else {
                                stringResource(R.string.settings_activate)
                            },
                            selected = active,
                            onClick = onActivate,
                        )
                    },
                )
                MochiListRow(
                    title = stringResource(R.string.settings_capabilities),
                    subtitle = item.granted.joinToString(", ") { it.wireName },
                )
                // 覆盖范围(docs/multi-backend.md §8):来源标记区分"作者声明/数据派生/城市中心/探测",
                // 让"为什么自动选到这座城"可解释;未知则明说它不参与自动选城。
                MochiListRow(
                    title = stringResource(R.string.settings_coverage),
                    subtitle = coverageText(item.coverage),
                )
                if (item.manifest.netAllowlist.isNotEmpty()) {
                    MochiListRow(
                        title = stringResource(R.string.settings_net_allowlist),
                        subtitle = item.manifest.netAllowlist.joinToString(", "),
                    )
                }
                // 原生协议族准备态(GTFS 摄入/下载,docs/gtfs-native.md §8/§6.1):
                // 进度/错误文本可能超行副标题两行上限,保留自由文本形态。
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
                        style = MochiTheme.textStyles.subhead,
                        color = if (prep is BackendPreparation.Failed) {
                            MochiTheme.colorScheme.error
                        } else {
                            MochiTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.fillMaxWidth().padding(CardTextPadding),
                    )
                    if (prep is BackendPreparation.Failed && prep.retryable) {
                        MochiListButton(
                            text = stringResource(R.string.settings_prep_retry),
                            onClick = onRetry,
                        )
                    }
                }
                if (item.manifest.settings.isNotEmpty()) {
                    Text(
                        stringResource(R.string.settings_config_title),
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(CardTextPadding),
                    )
                    item.manifest.settings.fastForEach { spec ->
                        SettingField(
                            spec = spec,
                            value = configValues[spec.key] ?: spec.default.orEmpty(),
                            // 后端声明了 city 块且这个键就是城市参数 → 渲染城市选择器(§6.1/§7.2);
                            // 目录不可用(Unavailable/NotApplicable)时自动退回普通文本框。
                            cityDirectory = cityDirectory
                                ?.takeIf { spec.key == item.manifest.cityParam },
                            // 「自动」解析出的具体城市:只在城市参数这一项上显示
                            autoCityId = autoCityId
                                ?.takeIf { spec.key == item.manifest.cityParam },
                            onValueChange = { value -> onConfigValueChange(spec.key, value) },
                        )
                    }
                    MochiButton(
                        onClick = { onSaveConfig(item.manifest, configValues) },
                        modifier = Modifier
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
                            .testTag("settings/config-save"),
                    ) {
                        Text(stringResource(R.string.settings_save_config))
                    }
                }
            }
            is BackendState.Disabled -> {
                MochiListRow(title = item.id.raw)
                Text(
                    stringResource(R.string.settings_backend_disabled) + ": " + item.reason,
                    style = MochiTheme.textStyles.subhead,
                    color = MochiTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(CardTextPadding),
                )
            }
        }
    }
}

@Composable
private fun SettingField(
    spec: SettingSpec,
    value: String,
    cityDirectory: CityDirectory? = null,
    autoCityId: String? = null,
    onValueChange: (String) -> Unit,
) {
    // 城市选择器可用(目录 Ready)时优先于普通文本框:用户不需要知道城市 id 长什么样
    if (cityDirectory is CityDirectory.Ready && cityDirectory.cities.isNotEmpty()) {
        CitySelector(
            title = spec.title,
            cities = cityDirectory.cities,
            selected = value,
            stale = cityDirectory.stale,
            autoCityId = autoCityId,
            onSelect = onValueChange,
        )
        return
    }
    when (spec.kind) {
        SettingKind.TOGGLE -> MochiListRow(
            title = spec.title,
            trailing = {
                MochiSwitch(
                    checked = value.toBoolean(),
                    onCheckedChange = { onValueChange(it.toString()) },
                )
            },
        )
        SettingKind.SECRET, SettingKind.PASSWORD -> MochiListTextFieldRow(
            value = value,
            onValueChange = onValueChange,
            label = spec.title,
            secure = true,
        )
        SettingKind.ENDPOINT, SettingKind.TEXT -> MochiListTextFieldRow(
            value = value,
            onValueChange = onValueChange,
            label = spec.title + if (spec.required) " *" else "",
            keyboardOptions = if (spec.kind == SettingKind.ENDPOINT) {
                KeyboardOptions(keyboardType = KeyboardType.Uri)
            } else {
                KeyboardOptions.Default
            },
        )
    }
}

/** 准备态进度的人类可读字节数。 */
private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}

/**
 * 城市选择器(docs/multi-backend.md §6.1/§7.2):可搜索的弹层列表 + 「自动」项。
 *
 * 为什么不是下拉框:目录可能数百项且带同名城市,必须能按名字/区划搜索。
 * 存值仍是该后端自己的城市 id —— 用户看不到也不需要理解这个 id;
 * 「自动」写入 [CITY_AUTO] 哨兵,由宿主在物化 site 时解析(插件永远见不到哨兵)。
 * [stale] = 目录是上次快照(本次拉取失败),给一条轻提示但**不停用**选择器。
 * [autoCityId] 非空时把「自动」显示成具体城市——自动不该是黑盒。
 */
@Composable
private fun CitySelector(
    title: String,
    cities: List<CityInfo>,
    selected: String,
    stale: Boolean,
    autoCityId: String?,
    onSelect: (String) -> Unit,
) {
    val sheetState = rememberShownMochiSheetState()
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val selectedCity = cities.firstOrNull { it.id == selected }
    val isAuto = selected.isBlank() || selected == CITY_AUTO
    val autoCity = autoCityId?.let { id -> cities.firstOrNull { it.id == id } }
    val label = when {
        isAuto -> autoCity?.let { stringResource(R.string.settings_city_auto_resolved, cityLabel(it)) }
            ?: stringResource(R.string.settings_city_auto)
        selectedCity != null -> cityLabel(selectedCity)
        // 目录里没有的已存值:原样显示,并允许用户改选(常见于目录更新后城市下线)
        else -> selected
    }

    MochiListRow(
        title = title,
        subtitle = stringResource(if (stale) R.string.settings_city_stale else R.string.settings_city_subtitle, label),
        trailing = {
            MochiChip(
                label = stringResource(R.string.settings_city_change),
                selected = false,
                onClick = {
                    query = ""
                    open = true
                },
            )
        },
    )

    if (!open) return
    val filtered = remember(query, cities) {
        val q = query.trim()
        if (q.isEmpty()) {
            cities
        } else {
            cities.filter { it.name.contains(q, ignoreCase = true) || it.region?.contains(q, ignoreCase = true) == true }
        }
    }
    MochiSheet(state = sheetState, onDismiss = { open = false }) {
        MochiSheetContent {
            MochiListTextFieldRow(
                value = query,
                onValueChange = { query = it },
                label = stringResource(R.string.settings_city_search),
            )
            MochiListRow(
                title = stringResource(R.string.settings_city_auto),
                subtitle = stringResource(R.string.settings_city_auto_hint),
                checked = selected.isBlank() || selected == CITY_AUTO,
                onClick = {
                    onSelect(CITY_AUTO)
                    open = false
                },
            )
            LazyColumn(Modifier.fillMaxWidth()) {
                items(filtered, key = { it.id }) { city ->
                    MochiListRow(
                        title = cityLabel(city),
                        subtitle = if (city.center == null) {
                            stringResource(R.string.settings_city_no_center)
                        } else {
                            null
                        },
                        // 选中态走行组件自带 checked(带无障碍语义与主题色勾标),不自造 trailing 图标
                        checked = city.id == selected,
                        onClick = {
                            onSelect(city.id)
                            open = false
                        },
                    )
                }
            }
        }
    }
}

/** 「上海 · 上海市」;区划与名字重复(直辖市的 name==region)时不重复显示。 */
@Composable
private fun cityLabel(city: CityInfo): String =
    city.region?.takeIf { it.isNotBlank() && it != city.name }?.let { "${city.name} · $it" } ?: city.name

/**
 * 覆盖范围文案(docs/multi-backend.md §8):范围 + 来源,让"为什么自动选到这座城"可解释。
 * 无 bounds 时明说"不参与自动选城",而不是留空让用户以为是 bug。
 */
@Composable
private fun coverageText(coverage: BackendCoverage?): String {
    val bounds = coverage?.bounds
        ?: return stringResource(R.string.settings_coverage_unknown)
    val area = stringResource(
        R.string.settings_coverage_area,
        "%.2f".format(bounds.minLon),
        "%.2f".format(bounds.minLat),
        "%.2f".format(bounds.maxLon),
        "%.2f".format(bounds.maxLat),
    )
    return when (coverage.source) {
        CoverageSource.DECLARED -> stringResource(R.string.settings_coverage_declared, area)
        CoverageSource.DERIVED -> stringResource(R.string.settings_coverage_derived, area)
        CoverageSource.CITY_CENTER -> stringResource(R.string.settings_coverage_city_center, area)
        CoverageSource.PROBED -> stringResource(R.string.settings_coverage_probed, area)
        CoverageSource.UNKNOWN -> stringResource(R.string.settings_coverage_unknown)
    }
}
