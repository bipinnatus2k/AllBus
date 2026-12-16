package io.allbus.feature.settings

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.datastore.QuietHours
import io.allbus.core.designsystem.theme.Blue40
import io.allbus.core.designsystem.theme.BrandOrange40
import io.allbus.core.designsystem.theme.Green40
import io.allbus.core.designsystem.theme.Pink40
import io.allbus.core.designsystem.theme.Purple40
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.ThemeColor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.theme.MochiTheme

/** 四个分组卡之间的间距(§5.1 间距节奏;LazyColumn spacedBy 与 mochiListSection 同值)。 */
private val SectionItemSpacing = 12.dp

/** 子页滚动内容留白;底部 88dp 让开悬浮底栏(沿用既有设置页口径)。 */
private val ScreenContentPaddingValues =
    androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 88.dp)

// ── 外观设置页 ──────────────────────────────────────────────────────────────────

/**
 * 外观设置页(设计稿「外观设置」,方案 §3.3 S3/S4):背景模式四卡单选、主题色五色块单选、
 * 氛围强度滑块(0..100,拖动即时写库预览)、「显示」组两个开关。
 * 状态来自 [SettingsStore] 流,写入即回流,全 App 主题由工单 03 接线即时生效。
 */
@Composable
@Suppress("LongMethod") // 屏级装配:四组设置集中表达,拆分只增加跳转成本(与 SettingsScreen 同口径)
fun AppearanceSettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val prefs by viewModel.appearancePrefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // mochiListSection 非组合上下文,header 字符串先在外面解析(库内既有写法)。
    val displayHeader = stringResource(R.string.settings_appearance_display)

    AppScaffold(
        modifier = modifier,
        title = stringResource(R.string.settings_appearance_title),
        navigationIcon = {
            MochiBarIconButton(onClick = onNavigateUp) {
                MochiIonicon(name = "chevron-back", contentDescription = null)
            }
        },
    ) {
        CompositionLocalProvider(LocalMochiListItemSpacing provides SectionItemSpacing) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = ScreenContentPaddingValues,
                verticalArrangement = Arrangement.spacedBy(SectionItemSpacing),
            ) {
                // 背景模式:四卡单选(每卡预览 + 文字)
                item(key = "background-mode") {
                    Text(
                        text = stringResource(R.string.settings_appearance_background_mode),
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp, start = 4.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        BackgroundMode.entries.forEach { mode ->
                            BackgroundModeCard(
                                mode = mode,
                                selected = mode == prefs.backgroundMode,
                                label = stringResource(backgroundModeLabelRes(mode)),
                                contentDescription = stringResource(backgroundModeLabelRes(mode)),
                                modifier = Modifier.weight(1f).testTag("settings/appearance/bg-${mode.raw}"),
                                onSelect = {
                                    scope.launch { viewModel.setBackgroundMode(mode) }
                                },
                            )
                        }
                    }
                }

                // 主题色:五色块单选(色块取工单 03 五套主题色主色)
                item(key = "theme-color") {
                    Text(
                        text = stringResource(R.string.settings_appearance_theme_color),
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp, bottom = 8.dp, start = 4.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.padding(start = 4.dp),
                    ) {
                        ThemeColor.entries.forEach { color ->
                            val labelRes = themeColorLabelRes(color)
                            ThemeColorSwatch(
                                color = themeColorSwatchColor(color),
                                selected = color == prefs.themeColor,
                                contentDescription = stringResource(labelRes),
                                modifier = Modifier.testTag("settings/appearance/color-${color.raw}"),
                                onSelect = {
                                    scope.launch { viewModel.setThemeColor(color) }
                                },
                            )
                        }
                    }
                }

                // 氛围强度:滑块 0..100,显示百分比;本地镜像保证拖动跟手,松手写库
                item(key = "ambience") {
                    AmbienceSection(
                        strength = prefs.ambienceStrength,
                        onStrengthChange = { v -> scope.launch { viewModel.setAmbienceStrength(v) } },
                    )
                }

                // 「显示」分组:两个开关
                mochiListSection(
                    key = "display",
                    header = displayHeader,
                ) {
                    item(key = "show-map") {
                        MochiListRow(
                            title = stringResource(R.string.settings_appearance_show_map),
                            modifier = Modifier.testTag("settings/appearance/show-map"),
                            trailing = {
                                MochiSwitch(
                                    checked = prefs.showMapEnabled,
                                    onCheckedChange = { v ->
                                        scope.launch { viewModel.setShowMapEnabled(v) }
                                    },
                                    modifier = Modifier.testTag("settings/appearance/show-map-switch"),
                                )
                            },
                        )
                    }
                    item(key = "follow-day-night") {
                        MochiListRow(
                            title = stringResource(R.string.settings_appearance_follow_day_night),
                            modifier = Modifier.testTag("settings/appearance/follow-day-night"),
                            trailing = {
                                MochiSwitch(
                                    checked = prefs.followDayNightEnabled,
                                    onCheckedChange = { v ->
                                        scope.launch { viewModel.setFollowDayNightEnabled(v) }
                                    },
                                    modifier = Modifier.testTag("settings/appearance/follow-day-night-switch"),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 背景模式卡:上半预览色块 + 下半文字,选中态描边 + 对勾语义。 */
@Composable
private fun BackgroundModeCard(
    mode: BackgroundMode,
    selected: Boolean,
    label: String,
    contentDescription: String,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = if (selected) {
        MochiTheme.colorScheme.primary
    } else {
        MochiTheme.colorScheme.outlineVariant
    }
    Column(
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .border(2.dp, borderColor, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .clickable(onClick = onSelect)
            .semantics { this.contentDescription = contentDescription }
            .padding(bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(backgroundModePreviewColor(mode)),
        )
        Text(
            text = label,
            style = MochiTheme.textStyles.subhead,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** 主题色块:圆形色块,选中态外圈描边;无障碍名称走资源字符串。 */
@Composable
private fun ThemeColorSwatch(
    color: Color,
    selected: Boolean,
    contentDescription: String,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ringColor = if (selected) MochiTheme.colorScheme.primary else Color.Transparent
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .border(3.dp, ringColor, CircleShape)
            .padding(3.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(onClick = onSelect)
            .semantics { this.contentDescription = contentDescription },
    )
}

/**
 * 氛围强度行:滑块 + 百分比文案。
 * 本地镜像 [local] 保证拖动过程跟手(不等待 DataStore 回流),松手时写库;
 * 外部值变化时同步本地值,避免滑块回弹。
 */
@Composable
private fun AmbienceSection(
    strength: Int,
    onStrengthChange: (Int) -> Unit,
) {
    var local by remember(strength) { mutableFloatStateOf(strength.toFloat()) }
    Column(modifier = Modifier.padding(top = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_appearance_ambience),
                style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.settings_appearance_ambience_value, local.roundToInt()),
                style = MochiTheme.textStyles.subhead.copy(textAlign = TextAlign.End),
                modifier = Modifier.weight(1f),
            )
        }
        MochiSlider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onStrengthChange(local.roundToInt()) },
            modifier = Modifier.fillMaxWidth().testTag("settings/appearance/ambience-slider"),
            valueRange = 0f..100f,
        )
    }
}

/** 背景模式文案资源(自动/天气/中性/关闭)。 */
internal fun backgroundModeLabelRes(mode: BackgroundMode): Int = when (mode) {
    BackgroundMode.AUTO -> R.string.settings_appearance_bg_auto
    BackgroundMode.WEATHER -> R.string.settings_appearance_bg_weather
    BackgroundMode.NEUTRAL -> R.string.settings_appearance_bg_neutral
    BackgroundMode.OFF -> R.string.settings_appearance_bg_off
}

/** 主题色无障碍名称资源(蓝/绿/橙/紫/粉)。 */
private fun themeColorLabelRes(color: ThemeColor): Int = when (color) {
    ThemeColor.BLUE -> R.string.settings_appearance_color_blue
    ThemeColor.GREEN -> R.string.settings_appearance_color_green
    ThemeColor.ORANGE -> R.string.settings_appearance_color_orange
    ThemeColor.PURPLE -> R.string.settings_appearance_color_purple
    ThemeColor.PINK -> R.string.settings_appearance_color_pink
}

/** 五套主题色主色(工单 03 toneFamily primary tone40),色块直接取此值。 */
private fun themeColorSwatchColor(color: ThemeColor): Color = when (color) {
    ThemeColor.BLUE -> Blue40
    ThemeColor.GREEN -> Green40
    ThemeColor.ORANGE -> BrandOrange40
    ThemeColor.PURPLE -> Purple40
    ThemeColor.PINK -> Pink40
}

/** 背景模式预览块颜色:自动=中性底,天气=蓝,中性=灰,关闭=深灰(仅预览区分,非真实光场)。 */
private fun backgroundModePreviewColor(mode: BackgroundMode): Color = when (mode) {
    BackgroundMode.AUTO -> Color(0xFFE8EAF6)
    BackgroundMode.WEATHER -> Color(0xFFBBDEFB)
    BackgroundMode.NEUTRAL -> Color(0xFFE0E0E0)
    BackgroundMode.OFF -> Color(0xFF9E9E9E)
}

// ── 通知设置页 ──────────────────────────────────────────────────────────────────

/**
 * 通知设置页(设计稿「通知设置」,方案 §3.3 S5):三全局开关 + 规则组(提前提醒/免打扰/提醒声音)
 * + 通知权限行。到站提醒关闭时「提前提醒」整行置灰并保留当前值(S5 联动,纯函数在
 * [leadStopsRowEnabled])。本页只写开关,不发通知。
 */
@Composable
@Suppress("LongMethod") // 屏级装配:三开关+规则组+权限组集中表达,拆分只增加跳转成本(与 SettingsScreen 同口径)
fun NotificationSettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val prefs by viewModel.notificationPrefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 系统通知权限:POST_NOTIFICATIONS(33+) + 渠道启用状态。拒绝后提示行保留,
    // 点击再次请求(系统可能不再弹框,直接引导去系统设置)。
    var permissionGranted by remember {
        mutableStateOf(isNotificationPermissionGranted(context))
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionGranted = granted || isNotificationPermissionGranted(context)
    }
    fun requestPermissionOrOpenSettings() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        // 已授权但渠道被关 / 旧系统:跳系统通知设置页
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    var showLeadPicker by remember { mutableStateOf(false) }
    var showQuietPicker by remember { mutableStateOf(false) }
    // mochiListSection 非组合上下文,header 字符串先在外面解析(库内既有写法)。
    val typesHeader = stringResource(R.string.settings_notification_types_header)
    val rulesHeader = stringResource(R.string.settings_notification_rules_header)
    val permissionHeader = stringResource(R.string.settings_notification_permission_header)

    AppScaffold(
        modifier = modifier,
        title = stringResource(R.string.settings_notification_title),
        navigationIcon = {
            MochiBarIconButton(onClick = onNavigateUp) {
                MochiIonicon(name = "chevron-back", contentDescription = null)
            }
        },
    ) {
        CompositionLocalProvider(LocalMochiListItemSpacing provides SectionItemSpacing) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = ScreenContentPaddingValues,
                verticalArrangement = Arrangement.spacedBy(SectionItemSpacing),
            ) {
                // 通知类型组:三开关 + 小字说明
                mochiListSection(
                    key = "types",
                    header = typesHeader,
                ) {
                    item(key = "arrival") {
                        NotificationToggleRow(
                            title = stringResource(R.string.settings_notification_arrival),
                            subtitle = stringResource(R.string.settings_notification_arrival_hint),
                            checked = prefs.arrivalAlertsEnabled,
                            testTag = "settings/notification/arrival",
                            onCheckedChange = { v ->
                                scope.launch { viewModel.setArrivalAlertsEnabled(v) }
                            },
                        )
                    }
                    item(key = "operational") {
                        NotificationToggleRow(
                            title = stringResource(R.string.settings_notification_operational),
                            subtitle = stringResource(R.string.settings_notification_operational_hint),
                            checked = prefs.operationalAlertsEnabled,
                            testTag = "settings/notification/operational",
                            onCheckedChange = { v ->
                                scope.launch { viewModel.setOperationalAlertsEnabled(v) }
                            },
                        )
                    }
                    item(key = "service") {
                        NotificationToggleRow(
                            title = stringResource(R.string.settings_notification_service),
                            subtitle = stringResource(R.string.settings_notification_service_hint),
                            checked = prefs.serviceAlertsEnabled,
                            testTag = "settings/notification/service",
                            onCheckedChange = { v ->
                                scope.launch { viewModel.setServiceAlertsEnabled(v) }
                            },
                        )
                    }
                }

                // 通知规则组
                mochiListSection(
                    key = "rules",
                    header = rulesHeader,
                ) {
                    item(key = "lead") {
                        val enabled = leadStopsRowEnabled(prefs.arrivalAlertsEnabled)
                        MochiListRow(
                            title = stringResource(R.string.settings_notification_lead_title),
                            subtitle = stringResource(R.string.settings_notification_lead_value, prefs.alertLeadStops),
                            enabled = enabled,
                            onClick = { if (enabled) showLeadPicker = true },
                            chevron = enabled,
                            modifier = Modifier.testTag("settings/notification/lead"),
                        )
                    }
                    item(key = "quiet") {
                        MochiListRow(
                            title = stringResource(R.string.settings_notification_quiet_title),
                            subtitle = formatQuietHoursRange(prefs.quietHours),
                            onClick = { showQuietPicker = true },
                            chevron = true,
                            modifier = Modifier.testTag("settings/notification/quiet"),
                        )
                    }
                    item(key = "sound") {
                        MochiListRow(
                            title = stringResource(R.string.settings_notification_sound_title),
                            subtitle = stringResource(R.string.settings_notification_sound_value),
                            enabled = false,
                            modifier = Modifier.testTag("settings/notification/sound"),
                        )
                    }
                }

                // 通知权限组
                mochiListSection(
                    key = "permission",
                    header = permissionHeader,
                ) {
                    item(key = "permission-row") {
                        if (permissionGranted) {
                            MochiListRow(
                                title = stringResource(R.string.settings_notification_permission_title),
                                subtitle = stringResource(R.string.settings_notification_permission_granted),
                                modifier = Modifier.testTag("settings/notification/permission"),
                            )
                        } else {
                            MochiListRow(
                                title = stringResource(R.string.settings_notification_permission_title),
                                subtitle = stringResource(R.string.settings_notification_permission_denied),
                                onClick = { requestPermissionOrOpenSettings() },
                                chevron = true,
                                modifier = Modifier.testTag("settings/notification/permission"),
                            )
                            Text(
                                text = stringResource(R.string.settings_notification_permission_cta),
                                style = MochiTheme.textStyles.subhead,
                                color = MochiTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clickable(onClick = { requestPermissionOrOpenSettings() })
                                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showLeadPicker) {
        LeadStopsPickerSheet(
            current = prefs.alertLeadStops,
            onSelect = { stops ->
                scope.launch { viewModel.setAlertLeadStops(stops) }
                showLeadPicker = false
            },
            onDismiss = { showLeadPicker = false },
        )
    }
    if (showQuietPicker) {
        QuietHoursPickerSheet(
            current = prefs.quietHours,
            onSave = { hours ->
                scope.launch { viewModel.setQuietHours(hours) }
                showQuietPicker = false
            },
            onDismiss = { showQuietPicker = false },
        )
    }
}

/** 通知开关行:标题 + 小字说明 + 右侧开关。 */
@Composable
private fun NotificationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    MochiListRow(
        title = title,
        subtitle = subtitle,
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

/** 系统通知权限是否已开启:33+ 查 POST_NOTIFICATIONS 运行时权限,<33 恒视为已开启;另查渠道总开关。 */
private fun isNotificationPermissionGranted(context: android.content.Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return false
    }
    val notificationManager =
        context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
    return notificationManager?.areNotificationsEnabled() ?: true
}

/** 提前提醒站数选择(1..5 站):半屏单选列表,点击即写并关闭。 */
@Composable
private fun LeadStopsPickerSheet(
    current: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = io.allbus.core.designsystem.semantic.rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetContent {
            Text(
                text = stringResource(R.string.settings_notification_lead_title),
                style = MochiTheme.textStyles.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth()) {
                items((1..5).toList(), key = { it }) { stops ->
                    MochiListRow(
                        title = stringResource(R.string.settings_notification_lead_value, stops),
                        checked = stops == current,
                        onClick = { onSelect(stops) },
                    )
                }
            }
        }
    }
}

/**
 * 免打扰设置弹层:开关 + 开始/结束时刻二十四点位步进选择(每 30 分钟一档,覆盖 0..23 时)。
 * 简单预设式操作即可读写 [QuietHours];精确分钟输入不在本页范围。
 */
@Composable
private fun QuietHoursPickerSheet(
    current: QuietHours,
    onSave: (QuietHours) -> Unit,
    onDismiss: () -> Unit,
) {
    var enabled by remember(current) { mutableStateOf(current.enabled) }
    var startTotal by remember(current) { mutableStateOf(current.startMinuteOfDay) }
    var endTotal by remember(current) { mutableStateOf(current.endMinuteOfDay) }
    var editingStart by remember { mutableStateOf(true) }
    val sheetState = io.allbus.core.designsystem.semantic.rememberShownMochiSheetState()

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetContent {
            Text(
                text = stringResource(R.string.settings_notification_quiet_title),
                style = MochiTheme.textStyles.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            MochiListRow(
                title = stringResource(R.string.settings_notification_quiet_enabled),
                trailing = {
                    MochiSwitch(checked = enabled, onCheckedChange = { enabled = it })
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MochiListRow(
                    title = stringResource(R.string.settings_notification_quiet_start),
                    subtitle = formatMinuteOfDay(startTotal),
                    checked = editingStart,
                    onClick = { editingStart = true },
                    modifier = Modifier.weight(1f),
                )
                MochiListRow(
                    title = stringResource(R.string.settings_notification_quiet_end),
                    subtitle = formatMinuteOfDay(endTotal),
                    checked = !editingStart,
                    onClick = { editingStart = false },
                    modifier = Modifier.weight(1f),
                )
            }
            // remember 必须在 LazyListScope 外调用;选项为常量,提前到组合层计算。
            val hourOptions = (0..23).map { h -> h * 60 }
            LazyColumn(
                Modifier.fillMaxWidth().height(220.dp).padding(top = 8.dp),
            ) {
                items(hourOptions, key = { it }) { minute ->
                    val selected = if (editingStart) minute == startTotal else minute == endTotal
                    MochiListRow(
                        title = formatMinuteOfDay(minute),
                        checked = selected,
                        onClick = {
                            if (editingStart) startTotal = minute else endTotal = minute
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = stringResource(R.string.settings_notification_quiet_cancel),
                    style = MochiTheme.textStyles.titleMedium,
                    color = MochiTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
                Text(
                    text = stringResource(R.string.settings_notification_quiet_save),
                    style = MochiTheme.textStyles.titleMedium,
                    color = MochiTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable(onClick = {
                            onSave(
                                QuietHours(
                                    enabled = enabled,
                                    startMinuteOfDay = startTotal,
                                    endMinuteOfDay = endTotal,
                                ),
                            )
                        })
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}
