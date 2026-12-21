@file:Suppress("TooManyFunctions") // 设置页 + 三子页 + 预览样本同文件集中表达

package io.allbus.feature.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.SupportingPaneScaffold
import androidx.compose.material3.adaptive.layout.SupportingPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.SupportingPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldValue
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculateThreePaneScaffoldValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.alerting.AlertRule
import io.allbus.core.alerting.AlightAlert
import io.allbus.core.alerting.AlightTriggerMode
import io.allbus.core.alerting.CommuteRepeat
import io.allbus.core.alerting.CommuteRoute
import io.allbus.core.alerting.CommuteTask
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CITY_AUTO
import io.allbus.core.backend.EngineKind
import io.allbus.core.data.CityDirectory
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.Capability
import io.allbus.core.model.CityInfo
import io.allbus.core.model.ThemeColor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/** 设置分类: 窄窗口为入口页, 宽窗口为主面板列表。 */
private enum class SettingsSection(val titleRes: Int) {
    Backends(R.string.settings_backends),
    Plugins(R.string.settings_plugins_title),
    Alerts(R.string.settings_alerts_title),
}

private val SettingsItemSpacing = 12.dp
private val SettingsContentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 88.dp)
private val PluginMimeTypes = arrayOf(
    "application/zip",
    "application/x-zip-compressed",
    "application/octet-stream",
    "*/*",
)

/** 双栏宽度分配:SupportingPaneScaffold 把剩余宽度都给主面板,按设计稿比例分配。 */
private const val MAIN_PANE_WIDTH_PROPORTION = 0.35f
private const val SUPPORTING_PANE_WIDTH_PROPORTION = 0.65f

/** 设置页自适应双栏布局状态。 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private class SettingsPaneLayout(
    val directive: PaneScaffoldDirective,
    val scaffoldValue: ThreePaneScaffoldValue,
    val singlePane: Boolean,
    val openSection: SettingsSection?,
    val backAction: (() -> Unit)?,
)

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun rememberSettingsPaneLayout(
    section: SettingsSection?,
    onCloseSection: () -> Unit,
    onNavigateUp: (() -> Unit)?,
): SettingsPaneLayout {
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val directive = calculatePaneScaffoldDirective(adaptiveInfo).copy(maxVerticalPartitions = 1)
    val scaffoldValue = calculateThreePaneScaffoldValue(
        maxHorizontalPartitions = directive.maxHorizontalPartitions,
        maxVerticalPartitions = directive.maxVerticalPartitions,
        adaptStrategies = SupportingPaneScaffoldDefaults.adaptStrategies(),
        currentDestination = section?.let {
            ThreePaneScaffoldDestinationItem(SupportingPaneScaffoldRole.Supporting, it)
        },
    )
    val singlePane = scaffoldValue[SupportingPaneScaffoldRole.Main] == PaneAdaptedValue.Hidden
    val openSection = section?.takeIf { singlePane }
    val backAction = when {
        openSection != null -> onCloseSection
        else -> onNavigateUp
    }
    return SettingsPaneLayout(directive, scaffoldValue, singlePane, openSection, backAction)
}

/** 设置主页操作意图:把一屏的导航与写操作收成一个入口,避免屏级组件参数膨胀。 */
private sealed interface SettingsHomeIntent {
    data class OpenSection(val section: SettingsSection) : SettingsHomeIntent
    data class Navigate(val destination: SettingsDestination) : SettingsHomeIntent
    data class ToggleShowMap(val enabled: Boolean) : SettingsHomeIntent
    data class ToggleWifiOnly(val enabled: Boolean) : SettingsHomeIntent
    data object ClearCache : SettingsHomeIntent
}

private enum class SettingsDestination {
    APPEARANCE,
    NOTIFICATION,
    ALIGHT_ALERT,
    COMMUTE_TASKS,
    ABOUT,
}

/** 支撑面板操作集合(与 viewModel 解耦,避免 @Composable 透传 ViewModel)。 */
private class SettingsPaneActions(
    val activate: (String) -> Unit,
    val saveConfig: (BackendManifest, Map<String, String>) -> Unit,
    val reloadBackends: () -> Unit,
    val setPluginEnabled: (String, Boolean) -> Unit,
    val installPlugin: () -> Unit,
    val addAlertRule: (String, String?, Int) -> Unit,
    val setAlertEnabled: (AlertRule, Boolean) -> Unit,
    val deleteAlertRule: (AlertRule) -> Unit,
)

/** 设置页副作用:事件 Toast 与缓存大小测量(状态/回调入参,不向子 Composable 传 ViewModel)。 */
@Composable
private fun SettingsEffects(
    events: Flow<SettingsEvent>,
    reportCacheSize: (Long) -> Unit,
    cacheDir: File,
    toastState: MochiToastState,
) {
    val resources = LocalResources.current
    LaunchedEffect(resources) {
        events.collect { event ->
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
    // 缓存大小在 IO 线程测量后回填(组合期不读文件系统)。
    LaunchedEffect(cacheDir, reportCacheSize) {
        val size = withContext(Dispatchers.IO) { directorySizeBytes(cacheDir) }
        reportCacheSize(size)
    }
}

/** 通知权限请求器:未授权时发起 POST_NOTIFICATIONS 请求(33+)。 */
@Composable
private fun rememberNotificationPermissionRequester(context: Context): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/**
 * 设置屏(v3 设计稿「设置」+ 方案 §3.3 S6):
 * 主面板为分组设置列表(外观与地图 / 通知 / 数据与隐私 / 高级 / 关于),支撑面板为代码独有的
 * 数据源/插件/到站提醒三子页;扩展宽度(≥840dp)双栏并排,窄窗口下支撑面板顶替主面板,
 * 顶栏切换为子页标题 + 返回键(docs/architecture.md §10/§12)。
 */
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
    val scope = rememberCoroutineScope()
    var section by rememberSaveable { mutableStateOf<SettingsSection?>(null) }

    val installPluginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::installPlugin) }
    val requestNotificationsIfNeeded = rememberNotificationPermissionRequester(context)
    SettingsEffects(
        events = viewModel.events,
        reportCacheSize = viewModel::reportCacheSize,
        cacheDir = context.cacheDir,
        toastState = toastState,
    )
    val layout = rememberSettingsPaneLayout(
        section = section,
        onCloseSection = { section = null },
        onNavigateUp = onNavigateUp,
    )
    val singlePane = layout.singlePane
    val openSection = layout.openSection
    val backAction = layout.backAction
    BackHandler(enabled = backAction != null) { backAction?.invoke() }

    val handleIntent: (SettingsHomeIntent) -> Unit = { intent ->
        when (intent) {
            is SettingsHomeIntent.OpenSection -> section = intent.section
            is SettingsHomeIntent.Navigate -> when (intent.destination) {
                SettingsDestination.APPEARANCE -> onNavigateToAppearance()
                SettingsDestination.NOTIFICATION -> onNavigateToNotification()
                SettingsDestination.ALIGHT_ALERT -> onNavigateToAlightAlert()
                SettingsDestination.COMMUTE_TASKS -> onNavigateToCommuteTasks()
                SettingsDestination.ABOUT -> onNavigateToAbout()
            }
            is SettingsHomeIntent.ToggleShowMap -> scope.launch { viewModel.setShowMapEnabled(intent.enabled) }
            is SettingsHomeIntent.ToggleWifiOnly -> viewModel.setWifiOnlyDownloadEnabled(intent.enabled)
            SettingsHomeIntent.ClearCache -> viewModel.clearCache(context.cacheDir)
        }
    }
    val paneActions = SettingsPaneActions(
        activate = viewModel::activate,
        saveConfig = viewModel::saveConfig,
        reloadBackends = viewModel::reloadBackends,
        setPluginEnabled = viewModel::setPluginEnabled,
        installPlugin = { installPluginLauncher.launch(PluginMimeTypes) },
        addAlertRule = { stopId, routeId, lead ->
            requestNotificationsIfNeeded()
            viewModel.addAlertRule(stopId, routeId, lead)
        },
        setAlertEnabled = viewModel::setAlertEnabled,
        deleteAlertRule = viewModel::deleteAlertRule,
    )

    Box(modifier.fillMaxSize().background(MochiDefaults.groupedBackground())) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = MochiTitleBarDefaults.Height),
        ) {
            SupportingPaneScaffold(
                directive = layout.directive,
                value = layout.scaffoldValue,
                mainPane = {
                    AnimatedPane(modifier = Modifier.preferredWidth(MAIN_PANE_WIDTH_PROPORTION)) {
                        SettingsHomePane(
                            state = state,
                            onIntent = handleIntent,
                        )
                    }
                },
                supportingPane = {
                    AnimatedPane(modifier = Modifier.preferredWidth(SUPPORTING_PANE_WIDTH_PROPORTION)) {
                        SettingsSupportingPane(
                            section = section,
                            showTitle = !singlePane,
                            state = state,
                            actions = paneActions,
                        )
                    }
                },
            )
        }
        MochiTitleBar(
            title = if (openSection != null) {
                stringResource(openSection.titleRes)
            } else {
                stringResource(R.string.settings_title)
            },
            modifier = Modifier.align(Alignment.TopCenter),
            navigationIcon = backAction?.let { action -> { MochiBackButton(onClick = action) } },
            background = MochiDefaults.groupedBackground(),
        )
        MochiToastHost(
            state = toastState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun SettingsHomePane(
    state: SettingsUiState,
    onIntent: (SettingsHomeIntent) -> Unit,
) {
    val appearanceHeader = stringResource(R.string.settings_group_appearance)
    val notificationHeader = stringResource(R.string.settings_group_notification)
    val dataHeader = stringResource(R.string.settings_group_data)
    val advancedHeader = stringResource(R.string.settings_group_advanced)
    val aboutHeader = stringResource(R.string.settings_group_about)

    CompositionLocalProvider(LocalMochiListItemSpacing provides SettingsItemSpacing) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = SettingsContentPadding,
            verticalArrangement = Arrangement.spacedBy(SettingsItemSpacing),
        ) {
            appearanceSettingsGroup(state, onIntent, appearanceHeader)
            notificationSettingsGroup(state, onIntent, notificationHeader)
            dataPrivacySettingsGroup(state, onIntent, dataHeader)
            advancedSettingsGroup(onIntent, advancedHeader)
            aboutSettingsGroup(onIntent, aboutHeader)
        }
    }
}

private fun LazyListScope.appearanceSettingsGroup(
    state: SettingsUiState,
    onIntent: (SettingsHomeIntent) -> Unit,
    header: String,
) {
    mochiListSection(key = "appearance-map", header = header) {
        row(key = "appearance") {
            SettingsValueRow(
                title = stringResource(R.string.settings_appearance_row),
                value = stringResource(backgroundModeLabelRes(state.appearance.backgroundMode)),
                testTagValue = "settings/appearance-row",
                onClick = { onIntent(SettingsHomeIntent.Navigate(SettingsDestination.APPEARANCE)) },
            )
        }
        row(key = "map") {
            SettingsToggleRow(
                title = stringResource(R.string.settings_map_row),
                checked = state.appearance.showMapEnabled,
                onCheckedChange = { onIntent(SettingsHomeIntent.ToggleShowMap(it)) },
                testTag = "settings/map-row",
            )
        }
        row(key = "region") {
            SettingsValueRow(
                title = stringResource(R.string.settings_region_row),
                value = currentCityLabel(state),
                testTagValue = "settings/region-row",
                onClick = { onIntent(SettingsHomeIntent.OpenSection(SettingsSection.Backends)) },
            )
        }
    }
}

private fun LazyListScope.notificationSettingsGroup(
    state: SettingsUiState,
    onIntent: (SettingsHomeIntent) -> Unit,
    header: String,
) {
    mochiListSection(key = "notification", header = header) {
        row(key = "notification-row") {
            SettingsValueRow(
                title = stringResource(R.string.settings_notification_row),
                value = stringResource(
                    R.string.settings_notification_count,
                    enabledNotificationCount(state.notification),
                ),
                testTagValue = "settings/notification-row",
                onClick = { onIntent(SettingsHomeIntent.Navigate(SettingsDestination.NOTIFICATION)) },
            )
        }
        row(key = "alight-row") {
            SettingsValueRow(
                title = stringResource(R.string.settings_alight_row),
                value = alightValueText(state.alightAlert),
                testTagValue = "settings/alight-row",
                onClick = { onIntent(SettingsHomeIntent.Navigate(SettingsDestination.ALIGHT_ALERT)) },
            )
        }
        row(key = "commute-row") {
            SettingsValueRow(
                title = stringResource(R.string.settings_commute_row),
                value = commuteValueText(state.commuteTask) ?: stringResource(R.string.settings_commute_empty),
                testTagValue = "settings/commute-row",
                onClick = { onIntent(SettingsHomeIntent.Navigate(SettingsDestination.COMMUTE_TASKS)) },
            )
        }
    }
}

private fun LazyListScope.dataPrivacySettingsGroup(
    state: SettingsUiState,
    onIntent: (SettingsHomeIntent) -> Unit,
    header: String,
) {
    mochiListSection(key = "data-privacy", header = header) {
        row(key = "clear-cache") {
            SettingsValueRow(
                title = stringResource(R.string.settings_clear_cache_row),
                value = formatCacheSize(state.dataPrivacy.cacheSizeBytes),
                testTagValue = "settings/clear-cache-row",
                onClick = { onIntent(SettingsHomeIntent.ClearCache) },
            )
        }
        row(key = "wifi-only") {
            SettingsToggleRow(
                title = stringResource(R.string.settings_wifi_download_row),
                checked = state.dataPrivacy.wifiOnlyDownloadEnabled,
                onCheckedChange = { onIntent(SettingsHomeIntent.ToggleWifiOnly(it)) },
                testTag = "settings/wifi-only-row",
            )
        }
    }
}

private fun LazyListScope.advancedSettingsGroup(
    onIntent: (SettingsHomeIntent) -> Unit,
    header: String,
) {
    mochiListSection(key = "advanced", header = header) {
        rows(
            items = SettingsSection.entries,
            key = { it.name },
            contentType = { "section" },
        ) { target ->
            MochiListRow(
                title = stringResource(target.titleRes),
                onClick = { onIntent(SettingsHomeIntent.OpenSection(target)) },
                chevron = true,
            )
        }
    }
}

private fun LazyListScope.aboutSettingsGroup(
    onIntent: (SettingsHomeIntent) -> Unit,
    header: String,
) {
    mochiListSection(key = "about", header = header) {
        row(key = "about-row") {
            MochiListRow(
                title = stringResource(R.string.settings_about),
                onClick = { onIntent(SettingsHomeIntent.Navigate(SettingsDestination.ABOUT)) },
                chevron = true,
            )
        }
    }
}

@Composable
private fun alightValueText(alert: io.allbus.core.alerting.AlightAlert?): String {
    val summary = alightAlertSummary(alert)
    return when (summary?.mode) {
        AlightTriggerMode.STOPS -> stringResource(R.string.settings_alight_value, summary.stopThreshold)
        AlightTriggerMode.TIME -> stringResource(R.string.settings_alight_value_minutes, summary.minuteThreshold)
        AlightTriggerMode.EITHER -> stringResource(
            R.string.settings_alight_value_either,
            summary.stopThreshold,
            summary.minuteThreshold,
        )
        null -> stringResource(R.string.settings_alight_empty)
    }
}

@Composable
private fun commuteValueText(task: io.allbus.core.alerting.CommuteTask?): String? {
    val summary = commuteSummary(task) ?: return null
    val repeatLabel = stringResource(
        when (summary.repeat) {
            CommuteRepeat.DAILY -> R.string.settings_commute_daily
            CommuteRepeat.WEEKDAYS -> R.string.settings_commute_weekdays
            CommuteRepeat.ONCE -> R.string.settings_commute_once
        },
    )
    return stringResource(R.string.settings_commute_weekdays_time, repeatLabel, summary.time)
}

@Composable
private fun SettingsSupportingPane(
    section: SettingsSection?,
    showTitle: Boolean,
    state: SettingsUiState,
    actions: SettingsPaneActions,
) {
    Column(Modifier.fillMaxSize()) {
        if (section != null && showTitle) {
            Text(
                text = stringResource(section.titleRes),
                style = MochiTheme.textStyles.titleLarge,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                null -> SettingsSectionPlaceholder()
                SettingsSection.Backends -> BackendsPane(
                    backends = state.backends,
                    activeId = state.activeId,
                    configs = state.configs,
                    cityDirectories = state.cityDirectories,
                    autoCities = state.autoCities,
                    onActivate = actions.activate,
                    onSaveConfig = actions.saveConfig,
                    onRetry = actions.reloadBackends,
                )

                SettingsSection.Plugins -> PluginsPane(
                    pluginToggles = state.pluginToggles,
                    onEnabledChange = actions.setPluginEnabled,
                    onInstallClick = actions.installPlugin,
                )

                SettingsSection.Alerts -> AlertsPane(
                    rules = state.alertRules,
                    onAdd = actions.addAlertRule,
                    onEnabledChange = actions.setAlertEnabled,
                    onDelete = actions.deleteAlertRule,
                )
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

// region Preview

/** 设置主页整屏:外观与地图 / 通知 / 数据与隐私 / 高级 / 关于五组列表(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsHomePreview() {
    AllBusTheme(isDynamicColor = false) {
        val state = remember { previewSettingsState() }
        Box(Modifier.fillMaxSize().background(MochiDefaults.groupedBackground())) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = MochiTitleBarDefaults.Height),
            ) {
                SettingsHomePane(state = state, onIntent = {})
            }
            MochiTitleBar(
                title = stringResource(R.string.settings_title),
                modifier = Modifier.align(Alignment.TopCenter),
                navigationIcon = { MochiBackButton(onClick = {}) },
                background = MochiDefaults.groupedBackground(),
            )
        }
    }
}

private fun previewSettingsState(): SettingsUiState = SettingsUiState(
    activeId = "demo",
    configs = mapOf("demo" to mapOf("city" to "shenzhen")),
    cityDirectories = mapOf(
        "demo" to CityDirectory.Ready(listOf(CityInfo(id = "shenzhen", name = "深圳"))),
    ),
    appearance = AppearancePrefs(
        backgroundMode = BackgroundMode.AUTO,
        themeColor = ThemeColor.BLUE,
        ambienceStrength = 50,
        showMapEnabled = false,
        followDayNightEnabled = true,
    ),
    notification = NotificationPrefs(
        arrivalAlertsEnabled = true,
        operationalAlertsEnabled = true,
        serviceAlertsEnabled = true,
        alertLeadStops = 2,
    ),
    dataPrivacy = DataPrivacyState(
        cacheSizeBytes = 128_000_000L,
        wifiOnlyDownloadEnabled = true,
    ),
    alightAlert = AlightAlert(
        routeId = "B737",
        routeName = "B737",
        directionId = "d1",
        vehicleId = "v1",
        boardingStopId = "s1",
        boardingStopName = "科技园总站",
        alightStopId = "s5",
        alightStopName = "深大地铁站",
        mode = AlightTriggerMode.STOPS,
        stopThreshold = 2,
        minuteThreshold = 3,
    ),
    commuteTask = CommuteTask(
        stopId = "s1",
        stopName = "科技园②站",
        routes = listOf(CommuteRoute("B737", "B737")),
        hour = 8,
        minute = 0,
        repeat = CommuteRepeat.WEEKDAYS,
    ),
)

// endregion

/** 设置子页整屏壳(窄屏单栏):返回 + 标题 + 子页正文(预览用)。 */
@Composable
private fun SettingsPanePreviewFrame(
    titleRes: Int,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MochiDefaults.groupedBackground())) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = MochiTitleBarDefaults.Height),
        ) {
            content()
        }
        MochiTitleBar(
            title = stringResource(titleRes),
            modifier = Modifier.align(Alignment.TopCenter),
            navigationIcon = { MochiBackButton(onClick = {}) },
            background = MochiDefaults.groupedBackground(),
        )
    }
}

/** 数据后端子页整屏(设置「高级」入口;浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsBackendsPanePreview() {
    AllBusTheme(isDynamicColor = false) {
        val active = previewBackendState()
        SettingsPanePreviewFrame(titleRes = R.string.settings_backends) {
            BackendsPane(
                backends = listOf(active),
                activeId = active.manifest.id.raw,
                configs = emptyMap(),
                cityDirectories = emptyMap(),
                autoCities = emptyMap(),
                onActivate = {},
                onSaveConfig = { _, _ -> },
                onRetry = {},
            )
        }
    }
}

/** 插件子页整屏(设置「高级」入口;浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsPluginsPanePreview() {
    AllBusTheme(isDynamicColor = false) {
        SettingsPanePreviewFrame(titleRes = R.string.settings_plugins_title) {
            PluginsPane(
                pluginToggles = listOf(
                    PluginToggle(id = "io.allbus.demo", enabled = true),
                    PluginToggle(id = "io.allbus.gtfs-elk", enabled = false),
                ),
                onEnabledChange = { _, _ -> },
                onInstallClick = {},
            )
        }
    }
}

/** 到站提醒子页整屏(设置「高级」入口;浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsAlertsPanePreview() {
    AllBusTheme(isDynamicColor = false) {
        SettingsPanePreviewFrame(titleRes = R.string.settings_alerts_title) {
            AlertsPane(
                rules = listOf(
                    AlertRule(id = 1, stopId = "s1", routeId = "B737", leadMinutes = 5, enabled = true),
                    AlertRule(id = 2, stopId = "s2", routeId = null, leadMinutes = 3, enabled = false),
                ),
                onAdd = { _, _, _ -> },
                onEnabledChange = { _, _ -> },
                onDelete = {},
            )
        }
    }
}

private fun previewBackendState(): BackendState.Active = BackendState.Active(
    manifest = BackendManifest(
        id = BackendId("io.allbus.demo"),
        name = "示例数据源",
        version = "1.0.0",
        protocol = "allbus.transit/1",
        engine = EngineKind.QUICKJS,
        capabilities = setOf(Capability.ROUTE_DETAIL, Capability.STOP_ARRIVALS),
    ),
    granted = setOf(Capability.ROUTE_DETAIL, Capability.STOP_ARRIVALS),
)
