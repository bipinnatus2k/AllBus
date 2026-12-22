@file:Suppress("TooManyFunctions") // 外观/通知两屏 + 弹层 + 预览集中表达

package io.allbus.feature.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.datastore.DEFAULT_REMINDER_SOUND
import io.allbus.core.datastore.QuietHours
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.designsystem.theme.Blue40
import io.allbus.core.designsystem.theme.BrandOrange40
import io.allbus.core.designsystem.theme.Green40
import io.allbus.core.designsystem.theme.Pink40
import io.allbus.core.designsystem.theme.Purple40
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.ThemeColor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

// ── 外观设置页 ──────────────────────────────────────────────────────────────────

/**
 * 外观设置页(v3 设计稿「外观设置」,方案 §3.3 S3/S4):
 * 背景模式 2×2 卡片单选、主题色五色块单选、氛围强度滑杆、「显示」组两个开关。
 * 状态来自 [SettingsStore] 流,写入即回流,全 App 主题由工单 03 接线即时生效。
 */
@Composable
fun AppearanceSettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val prefs by viewModel.appearancePrefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    AppearanceSettingsContent(
        prefs = prefs,
        modifier = modifier,
        onNavigateUp = onNavigateUp,
        onBackgroundModeChange = { mode -> scope.launch { viewModel.setBackgroundMode(mode) } },
        onThemeColorChange = { color -> scope.launch { viewModel.setThemeColor(color) } },
        onAmbienceCommit = { value -> scope.launch { viewModel.setAmbienceStrength(value) } },
        onShowMapChange = { enabled -> scope.launch { viewModel.setShowMapEnabled(enabled) } },
        onFollowDayNightChange = { enabled -> scope.launch { viewModel.setFollowDayNightEnabled(enabled) } },
    )
}

/** 外观设置无状态内容(真屏与整屏预览共用)。 */
@Composable
internal fun AppearanceSettingsContent(
    prefs: AppearancePrefs,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    onBackgroundModeChange: (BackgroundMode) -> Unit = {},
    onThemeColorChange: (ThemeColor) -> Unit = {},
    onAmbienceCommit: (Int) -> Unit = {},
    onShowMapChange: (Boolean) -> Unit = {},
    onFollowDayNightChange: (Boolean) -> Unit = {},
) {
    MochiCompactTitleScaffold(
        modifier = modifier,
        title = stringResource(R.string.settings_appearance_title),
        navigationIcon = { MochiBackButton(onClick = onNavigateUp) },
        contentSpacing = 12.dp,
    ) {
        AppearanceSectionTitle(stringResource(R.string.settings_appearance_background_mode))
        BackgroundModeGrid(
            selected = prefs.backgroundMode,
            onSelect = onBackgroundModeChange,
        )
        AppearanceSectionTitle(stringResource(R.string.settings_appearance_theme_color))
        ThemeColorRow(
            selected = prefs.themeColor,
            onSelect = onThemeColorChange,
        )
        AppearanceSectionTitle(stringResource(R.string.settings_appearance_ambience))
        AmbienceSlider(
            strength = prefs.ambienceStrength,
            onValueChangeFinished = onAmbienceCommit,
        )
        AppearanceSectionTitle(stringResource(R.string.settings_appearance_display))
        MochiListCard(Modifier.fillMaxWidth()) {
            SettingsSwitchRow(
                title = stringResource(R.string.settings_appearance_show_map),
                checked = prefs.showMapEnabled,
                tag = "settings/appearance/show-map",
                onCheckedChange = onShowMapChange,
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_appearance_follow_day_night),
                checked = prefs.followDayNightEnabled,
                tag = "settings/appearance/follow-day-night",
                onCheckedChange = onFollowDayNightChange,
            )
        }
    }
}

@Composable
private fun AppearanceSectionTitle(text: String) {
    Text(
        text = text,
        style = MochiTheme.textStyles.navTitle,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun BackgroundModeGrid(
    selected: BackgroundMode,
    onSelect: (BackgroundMode) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BackgroundMode.entries.chunked(2).forEach { rowModes ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowModes.forEach { mode ->
                    BackgroundModeCard(
                        mode = mode,
                        selected = mode == selected,
                        label = stringResource(backgroundModeLabelRes(mode)),
                        onClick = { onSelect(mode) },
                        modifier = Modifier.weight(1f).testTag("settings/appearance/bg-${mode.raw}"),
                    )
                }
            }
        }
    }
}

/** 背景模式卡(设计稿 173×68,r16):左侧模式预览色块 + 右侧标签,选中 2dp 主色描边。 */
@Composable
private fun BackgroundModeCard(
    mode: BackgroundMode,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = remember { MochiRoundedRectangle(16.dp) }
    val borderColor = if (selected) MochiTheme.colorScheme.primary else Color.Transparent
    Row(
        modifier = modifier
            .height(68.dp)
            .clip(shape)
            .background(MochiDefaults.groupedContainer())
            .border(2.dp, borderColor, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BackgroundModePreview(mode)
        Text(
            text = label,
            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
            color = MochiTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 模式预览色块:自动=蓝→绿渐变、天气=蓝渐变、中性=灰、关闭=浅灰白描边。 */
@Composable
private fun BackgroundModePreview(mode: BackgroundMode) {
    val shape = remember { MochiRoundedRectangle(10.dp) }
    val fill = when (mode) {
        BackgroundMode.AUTO -> Modifier.background(
            Brush.linearGradient(listOf(Color(0xFFD6E6FF), Color(0xFFD8F4E4))),
            shape,
        )

        BackgroundMode.WEATHER -> Modifier.background(
            Brush.linearGradient(listOf(Color(0xFFD7E7FF), Color(0xFFBBD9FF))),
            shape,
        )

        BackgroundMode.NEUTRAL -> Modifier.background(Color(0xFFE5E7EB), shape)

        BackgroundMode.OFF ->
            Modifier
                .background(Color(0xFFF7F8FA), shape)
                .border(1.dp, Color(0xFFDDE2EA), shape)
    }
    Box(Modifier.size(36.dp).clip(shape).then(fill))
}

@Composable
private fun ThemeColorRow(
    selected: ThemeColor,
    onSelect: (ThemeColor) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThemeColor.entries.forEach { color ->
            val labelRes = themeColorLabelRes(color)
            val label = stringResource(labelRes)
            ThemeColorSwatch(
                color = themeColorSwatchColor(color),
                selected = color == selected,
                contentDescription = label,
                onClick = { onSelect(color) },
                modifier = Modifier.testTag("settings/appearance/color-${color.raw}"),
            )
        }
    }
}

@Composable
private fun ThemeColorSwatch(
    color: Color,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ringColor = if (selected) MochiTheme.colorScheme.primary else Color.Transparent
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .border(2.dp, ringColor, CircleShape)
            .padding(4.dp)
            .clip(CircleShape)
            .background(color)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
    )
}

@Composable
private fun AmbienceSlider(
    strength: Int,
    onValueChangeFinished: (Int) -> Unit,
) {
    // 拖动过程本地镜像保证跟手，松手才写库；外部值变化时重置镜像。
    var local by remember(strength) { mutableFloatStateOf(strength.toFloat()) }
    MochiSlider(
        value = local,
        onValueChange = { local = it },
        onValueChangeFinished = { onValueChangeFinished(local.roundToInt()) },
        modifier = Modifier.fillMaxWidth().testTag("settings/appearance/ambience-slider"),
        valueRange = 0f..100f,
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    MochiListRow(
        title = title,
        modifier = Modifier.testTag(tag),
        trailing = {
            MochiSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag("$tag-switch"),
            )
        },
    )
}

/** 背景模式文案资源(自动/天气/中性/关闭)。 */
internal fun backgroundModeLabelRes(mode: BackgroundMode): Int = when (mode) {
    BackgroundMode.AUTO -> R.string.settings_appearance_bg_auto
    BackgroundMode.WEATHER -> R.string.settings_appearance_bg_weather
    BackgroundMode.NEUTRAL -> R.string.settings_appearance_bg_neutral
    BackgroundMode.OFF -> R.string.settings_appearance_bg_off
}

private fun themeColorLabelRes(color: ThemeColor): Int = when (color) {
    ThemeColor.BLUE -> R.string.settings_appearance_color_blue
    ThemeColor.GREEN -> R.string.settings_appearance_color_green
    ThemeColor.ORANGE -> R.string.settings_appearance_color_orange
    ThemeColor.PURPLE -> R.string.settings_appearance_color_purple
    ThemeColor.PINK -> R.string.settings_appearance_color_pink
}

/** 五套主题色主色(工单 03 toneFamily primary tone40)。 */
private fun themeColorSwatchColor(color: ThemeColor): Color = when (color) {
    ThemeColor.BLUE -> Blue40
    ThemeColor.GREEN -> Green40
    ThemeColor.ORANGE -> BrandOrange40
    ThemeColor.PURPLE -> Purple40
    ThemeColor.PINK -> Pink40
}

// ── 通知设置页 ──────────────────────────────────────────────────────────────────

/**
 * 通知设置页(v3 设计稿「通知设置」,方案 §3.3 S5):三全局开关 + 规则组(提前提醒/免打扰/提醒声音)
 * + 通知权限行。到站提醒关闭时「提前提醒」整行置灰并保留当前值(S5 联动,纯函数在
 * [leadStopsRowEnabled])。本页只写开关,不发通知。
 */
@Composable
fun NotificationSettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val prefs by viewModel.notificationPrefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var permissionGranted by remember { mutableStateOf(isNotificationPermissionGranted(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionGranted = granted || isNotificationPermissionGranted(context)
    }
    val requestOrOpenSettings: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings(context)
        }
    }
    var showLeadPicker by remember { mutableStateOf(false) }
    var showQuietPicker by remember { mutableStateOf(false) }
    var showSoundPicker by remember { mutableStateOf(false) }

    NotificationSettingsContent(
        prefs = prefs,
        permissionGranted = permissionGranted,
        modifier = modifier,
        onNavigateUp = onNavigateUp,
        onArrivalChange = { enabled -> scope.launch { viewModel.setArrivalAlertsEnabled(enabled) } },
        onOperationalChange = { enabled -> scope.launch { viewModel.setOperationalAlertsEnabled(enabled) } },
        onServiceChange = { enabled -> scope.launch { viewModel.setServiceAlertsEnabled(enabled) } },
        onOpenLeadPicker = { showLeadPicker = true },
        onOpenQuietPicker = { showQuietPicker = true },
        onOpenSoundPicker = { showSoundPicker = true },
        onRequestPermission = requestOrOpenSettings,
    )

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
    if (showSoundPicker) {
        SoundPickerSheet(
            current = prefs.reminderSound,
            onSelect = { sound ->
                scope.launch { viewModel.setReminderSound(sound) }
                showSoundPicker = false
            },
            onDismiss = { showSoundPicker = false },
        )
    }
}

/** 通知设置无状态内容(真屏与整屏预览共用)。 */
@Composable
internal fun NotificationSettingsContent(
    prefs: NotificationPrefs,
    permissionGranted: Boolean,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    onArrivalChange: (Boolean) -> Unit = {},
    onOperationalChange: (Boolean) -> Unit = {},
    onServiceChange: (Boolean) -> Unit = {},
    onOpenLeadPicker: () -> Unit = {},
    onOpenQuietPicker: () -> Unit = {},
    onOpenSoundPicker: () -> Unit = {},
    onRequestPermission: () -> Unit = {},
) {
    MochiCompactTitleScaffold(
        modifier = modifier,
        title = stringResource(R.string.settings_notification_title),
        navigationIcon = { MochiBackButton(onClick = onNavigateUp) },
        contentSpacing = 12.dp,
    ) {
        NotificationTypesSection(
            prefs = prefs,
            onArrivalChange = onArrivalChange,
            onOperationalChange = onOperationalChange,
            onServiceChange = onServiceChange,
        )
        NotificationRulesSection(
            prefs = prefs,
            onOpenLeadPicker = onOpenLeadPicker,
            onOpenQuietPicker = onOpenQuietPicker,
            onOpenSoundPicker = onOpenSoundPicker,
        )
        NotificationPermissionSection(
            granted = permissionGranted,
            onRequest = onRequestPermission,
        )
    }
}

@Composable
private fun NotificationTypesSection(
    prefs: NotificationPrefs,
    onArrivalChange: (Boolean) -> Unit,
    onOperationalChange: (Boolean) -> Unit,
    onServiceChange: (Boolean) -> Unit,
) {
    MochiListSection {
        NotificationToggleRow(
            title = stringResource(R.string.settings_notification_arrival),
            checked = prefs.arrivalAlertsEnabled,
            testTag = "settings/notification/arrival",
            onCheckedChange = onArrivalChange,
        )
        NotificationToggleRow(
            title = stringResource(R.string.settings_notification_operational),
            checked = prefs.operationalAlertsEnabled,
            testTag = "settings/notification/operational",
            onCheckedChange = onOperationalChange,
        )
        NotificationToggleRow(
            title = stringResource(R.string.settings_notification_service),
            checked = prefs.serviceAlertsEnabled,
            testTag = "settings/notification/service",
            onCheckedChange = onServiceChange,
        )
    }
}

@Composable
private fun NotificationRulesSection(
    prefs: NotificationPrefs,
    onOpenLeadPicker: () -> Unit,
    onOpenQuietPicker: () -> Unit,
    onOpenSoundPicker: () -> Unit,
) {
    MochiListSection {
        val leadEnabled = leadStopsRowEnabled(prefs.arrivalAlertsEnabled)
        MochiListRow(
            title = stringResource(R.string.settings_notification_lead_title),
            value = stringResource(R.string.settings_notification_lead_value, prefs.alertLeadStops),
            enabled = leadEnabled,
            onClick = onOpenLeadPicker,
            chevron = leadEnabled,
            modifier = Modifier.testTag("settings/notification/lead"),
        )
        MochiListRow(
            title = stringResource(R.string.settings_notification_quiet_title),
            value = formatQuietHoursRange(prefs.quietHours),
            onClick = onOpenQuietPicker,
            chevron = true,
            modifier = Modifier.testTag("settings/notification/quiet"),
        )
        MochiListRow(
            title = stringResource(R.string.settings_notification_sound_title),
            value = reminderSoundLabel(prefs.reminderSound),
            onClick = onOpenSoundPicker,
            chevron = true,
            modifier = Modifier.testTag("settings/notification/sound"),
        )
    }
}

@Composable
private fun NotificationPermissionSection(
    granted: Boolean,
    onRequest: () -> Unit,
) {
    MochiListSection {
        MochiListRow(
            title = stringResource(R.string.settings_notification_permission_title),
            value = stringResource(
                if (granted) {
                    R.string.settings_notification_permission_granted
                } else {
                    R.string.settings_notification_permission_denied
                },
            ),
            onClick = onRequest,
            chevron = true,
            modifier = Modifier.testTag("settings/notification/permission"),
        )
    }
}

/** 通知开关行:标题 + 右侧开关(设计稿无副标题说明)。 */
@Composable
private fun NotificationToggleRow(
    title: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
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

@Composable
private fun reminderSoundLabel(soundId: String): String =
    if (soundId == DEFAULT_REMINDER_SOUND) {
        stringResource(R.string.settings_notification_sound_value)
    } else {
        soundId
    }

private fun isNotificationPermissionGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return false
    }
    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
    return notificationManager?.areNotificationsEnabled() ?: true
}

private fun openNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** 提醒声音选择弹层:当前设置层只存默认提示音,先给出默认项,后续扩展只需追加选项。 */
@Composable
private fun SoundPickerSheet(
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetContent {
            Text(
                text = stringResource(R.string.settings_notification_sound_title),
                style = MochiTheme.textStyles.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            MochiListRow(
                title = stringResource(R.string.settings_notification_sound_value),
                checked = current == DEFAULT_REMINDER_SOUND,
                onClick = { onSelect(DEFAULT_REMINDER_SOUND) },
                modifier = Modifier.testTag("settings/notification/sound-default"),
            )
        }
    }
}

/** 提前提醒站数选择(1..5 站):半屏单选列表，点击即写并关闭。 */
@Composable
private fun LeadStopsPickerSheet(
    current: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberShownMochiSheetState()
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

/** 免打扰设置弹层:开关 + 开始/结束时刻二十四点位选择(整点档)。 */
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
    val sheetState = rememberShownMochiSheetState()
    val hourOptions = remember { (0..23).map { it * 60 } }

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
            LazyColumn(Modifier.fillMaxWidth().height(220.dp).padding(top = 8.dp)) {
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
                        .clickable(
                            onClick = {
                                onSave(
                                    QuietHours(
                                        enabled = enabled,
                                        startMinuteOfDay = startTotal,
                                        endMinuteOfDay = endTotal,
                                    ),
                                )
                            },
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

// region Preview

/** 外观设置整屏:背景模式 2×2 + 主题色五色 + 氛围强度 + 显示开关(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AppearanceSettingsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AppearanceSettingsContent(
                prefs = AppearancePrefs(
                    backgroundMode = BackgroundMode.AUTO,
                    themeColor = ThemeColor.BLUE,
                    ambienceStrength = 50,
                    showMapEnabled = true,
                    followDayNightEnabled = true,
                ),
            )
        }
    }
}

/** 通知设置整屏:三全局开关卡 + 规则卡(提前提醒/免打扰/提醒声音)+ 权限行(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NotificationSettingsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            NotificationSettingsContent(
                prefs = NotificationPrefs(
                    arrivalAlertsEnabled = true,
                    operationalAlertsEnabled = true,
                    serviceAlertsEnabled = true,
                    alertLeadStops = 2,
                    quietHours = QuietHours(
                        enabled = true,
                        startMinuteOfDay = 23 * 60,
                        endMinuteOfDay = 7 * 60,
                    ),
                ),
                permissionGranted = true,
            )
        }
    }
}

// endregion
