@file:Suppress("TooManyFunctions") // 单屏组件 + 弹层 + Preview/截图数据集中表达,拆分只增加跳转成本

package io.allbus.feature.alert

import android.content.res.Configuration
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.alerting.AlightAlert
import io.allbus.core.alerting.AlightAlertStatus
import io.allbus.core.alerting.AlightTriggerMode
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import kotlin.math.abs
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedItem
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.theme.MochiTheme

internal val AlightItemSpacing = 12.dp
internal val AlightContentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp)

private enum class ThresholdPicker { STOPS, MINUTES }

/**
 * 下车提醒页(工单 13,照设计稿「下车提醒」):
 * 顶栏返回 + 标题 → 行程摘要卡(线路徽标 / 区间 / 剩余提示或状态) →
 * 开关组(下车提醒) → 提醒方式分段 → 按站数/按时间取值行 → 震动/锁屏开关卡。
 *
 * 从线路详情进入时先走创建态(选跟踪车辆与下车站),点「开启」保存 ACTIVE 后切到行程态;
 * 从设置页/通知深链进入时直接展示已有行程(最新 ACTIVE,无则最近历史/空态指引)。
 * 所有设置修改即时写回仓库;剩余提示经 ViewModel 的 WhileSubscribed 轮询流刷新。
 */
@Composable
fun AlightAlertScreen(
    viewModel: AlightAlertViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val hint by viewModel.hint.collectAsStateWithLifecycle()
    AlightAlertScaffold(modifier = modifier, onNavigateUp = onNavigateUp) {
        when (val current = state) {
            AlightAlertUiState.Loading -> AlightCenteredText(stringResource(R.string.alight_loading))
            AlightAlertUiState.Empty -> AlightEmptyContent()
            AlightAlertUiState.NotFound -> AlightCenteredText(stringResource(R.string.alight_not_found))
            is AlightAlertUiState.Error -> AlightErrorContent(
                state = current,
                onRetry = viewModel::retryCreation,
            )
            is AlightAlertUiState.Create -> AlightCreateContent(
                state = current,
                onSelectVehicle = viewModel::selectVehicle,
                onSelectAlightStop = viewModel::selectAlightStop,
                onCreate = viewModel::create,
            )
            is AlightAlertUiState.Trip -> AlightTripContent(
                alert = current.alert,
                hint = hint,
                onEnabledChange = { enabled -> viewModel.setEnabled(current.alert.id, enabled) },
                onModeChange = { mode -> viewModel.setMode(current.alert.id, mode) },
                onStopThresholdChange = { value -> viewModel.setStopThreshold(current.alert.id, value) },
                onMinuteThresholdChange = { value -> viewModel.setMinuteThreshold(current.alert.id, value) },
                onVibrateChange = { value -> viewModel.setVibrate(current.alert.id, value) },
                onLockScreenChange = { value -> viewModel.setShowOnLockScreen(current.alert.id, value) },
                onDelete = { viewModel.delete(current.alert.id) },
            )
        }
    }
}

/** 下车提醒屏壳:顶栏「下车提醒」+ 返回(真屏与整屏预览共用)。 */
@Composable
private fun AlightAlertScaffold(
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    AppScaffold(
        modifier = modifier,
        title = stringResource(R.string.alight_title),
        navigationIcon = {
            MochiBarIconButton(onClick = onNavigateUp) {
                MochiIonicon(name = "chevron-back", contentDescription = null)
            }
        },
    ) {
        content()
    }
}

@Composable
private fun AlightCenteredText(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.bodyLarge,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AlightErrorContent(
    state: AlightAlertUiState.Error,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val message = when {
        state.error != null -> errorText(state.error)
        else -> stringResource(R.string.alight_create_error_context)
    }
    ErrorState(
        message = message,
        onRetry = if (state.error != null) onRetry else null,
        modifier = modifier.fillMaxSize(),
    )
}

/** 空态 / 历史指引(从设置页进入且没有任何提醒):提示去线路详情「更多」创建。 */
@Composable
internal fun AlightEmptyContent(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize().padding(24.dp).testTag("alight/empty"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.alight_empty_title),
                style = MochiTheme.textStyles.titleMedium,
            )
            Text(
                text = stringResource(R.string.alight_empty_guide),
                style = MochiTheme.textStyles.bodyMedium.copy(textAlign = TextAlign.Center),
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 行程态:摘要卡 + 开关组 + 提醒方式 + 提醒取值组 + 震动/锁屏卡。 */
@Composable
@Suppress("LongMethod", "LongParameterList") // 屏内分组与设计稿一一对应;各控件回调集中传入(默认项供 Preview / 截图复用)
internal fun AlightTripContent(
    alert: AlightAlert,
    hint: AlightHint,
    modifier: Modifier = Modifier,
    onEnabledChange: (Boolean) -> Unit = {},
    onModeChange: (AlightTriggerMode) -> Unit = {},
    onStopThresholdChange: (Int) -> Unit = {},
    onMinuteThresholdChange: (Int) -> Unit = {},
    onVibrateChange: (Boolean) -> Unit = {},
    onLockScreenChange: (Boolean) -> Unit = {},
    onDelete: () -> Unit = {},
) {
    var picker by rememberSaveable { mutableStateOf<ThresholdPicker?>(null) }
    CompositionLocalProvider(LocalMochiListItemSpacing provides AlightItemSpacing) {
        LazyColumn(
            modifier = modifier.fillMaxSize().testTag("alight/trip"),
            contentPadding = AlightContentPadding,
            verticalArrangement = Arrangement.spacedBy(AlightItemSpacing),
        ) {
            item(key = "summary") {
                AlightSummaryCard(
                    routeName = alert.routeName,
                    boardingStopName = alert.boardingStopName,
                    alightStopName = alert.alightStopName,
                    hintText = alightTripHintText(alert.status, hint),
                    modifier = Modifier.testTag("alight/summary"),
                )
            }
            mochiListSection(key = "enabled") {
                row(key = "enabled-row") {
                    MochiListRow(
                        title = stringResource(R.string.alight_switch_title),
                        modifier = Modifier.testTag("alight/switch-row"),
                        trailing = {
                            MochiSwitch(
                                checked = alert.status == AlightAlertStatus.ACTIVE,
                                onCheckedChange = onEnabledChange,
                                modifier = Modifier.testTag("alight/switch"),
                            )
                        },
                    )
                }
            }
            item(key = "mode") {
                AlightModeSelector(mode = alert.mode, onModeChange = onModeChange)
            }
            // 取值行:非当前方式置灰(保留当前值),对应方式才生效;EITHER 两行都可改。
            mochiListSection(key = "thresholds") {
                row(key = "stops-threshold") {
                    val stopsEnabled = alert.mode != AlightTriggerMode.TIME
                    MochiListRow(
                        title = stringResource(R.string.alight_threshold_stops_title),
                        value = stringResource(R.string.alight_threshold_stops_value, alert.stopThreshold),
                        enabled = stopsEnabled,
                        onClick = { if (stopsEnabled) picker = ThresholdPicker.STOPS },
                        chevron = stopsEnabled,
                        modifier = Modifier.testTag("alight/threshold/stops"),
                    )
                }
                row(key = "minutes-threshold") {
                    val minutesEnabled = alert.mode != AlightTriggerMode.STOPS
                    MochiListRow(
                        title = stringResource(R.string.alight_threshold_minutes_title),
                        value = stringResource(R.string.alight_threshold_minutes_value, alert.minuteThreshold),
                        enabled = minutesEnabled,
                        onClick = { if (minutesEnabled) picker = ThresholdPicker.MINUTES },
                        chevron = minutesEnabled,
                        modifier = Modifier.testTag("alight/threshold/minutes"),
                    )
                }
            }
            mochiListSection(key = "advanced") {
                row(key = "vibrate") {
                    AlightToggleRow(
                        title = stringResource(R.string.alight_vibrate),
                        checked = alert.vibrate,
                        testTag = "alight/vibrate",
                        onCheckedChange = onVibrateChange,
                    )
                }
                row(key = "lock-screen") {
                    AlightToggleRow(
                        title = stringResource(R.string.alight_lock_screen),
                        checked = alert.showOnLockScreen,
                        testTag = "alight/lock-screen",
                        onCheckedChange = onLockScreenChange,
                    )
                }
            }
            if (alert.status != AlightAlertStatus.ACTIVE) {
                item(key = "inactive-actions") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MochiButton(
                            onClick = onDelete,
                            style = MochiButtonStyle.Text,
                            modifier = Modifier.fillMaxWidth().testTag("alight/delete"),
                        ) {
                            Text(stringResource(R.string.alight_delete))
                        }
                        Text(
                            text = stringResource(R.string.alight_create_guide),
                            style = MochiTheme.textStyles.subhead,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
    picker?.let { target ->
        ThresholdPickerSheet(
            picker = target,
            alert = alert,
            onStopSelect = onStopThresholdChange,
            onMinuteSelect = onMinuteThresholdChange,
            onDismiss = { picker = null },
        )
    }
}

@Composable
private fun alightTripHintText(status: AlightAlertStatus, hint: AlightHint): String = when (status) {
    AlightAlertStatus.TRIGGERED -> stringResource(R.string.alight_status_triggered)
    AlightAlertStatus.FINISHED -> stringResource(R.string.alight_status_finished)
    AlightAlertStatus.ACTIVE -> alightHintText(hint)
}

@Composable
private fun alightHintText(hint: AlightHint): String = when (hint) {
    is AlightHint.Both -> stringResource(R.string.alight_hint_both, hint.stops, hint.minutes)
    is AlightHint.Stops -> stringResource(R.string.alight_hint_stops, hint.stops)
    is AlightHint.Minutes -> stringResource(R.string.alight_hint_minutes, hint.minutes)
    AlightHint.AtStop -> stringResource(R.string.alight_hint_at_stop)
    AlightHint.Waiting -> stringResource(R.string.alight_hint_waiting)
}

/** 行程摘要卡:线路徽标 + 区间 + 剩余提示(或已提醒/已结束状态)。 */
@Composable
internal fun AlightSummaryCard(
    routeName: String,
    boardingStopName: String,
    alightStopName: String,
    hintText: String,
    modifier: Modifier = Modifier,
) {
    MochiListCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AlightRouteBadge(routeName)
                Text(
                    text = stringResource(R.string.alight_trip_segment, boardingStopName, alightStopName),
                    style = MochiTheme.textStyles.titleMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = hintText,
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.primary,
                modifier = Modifier.testTag("alight/hint"),
            )
        }
    }
}

@Composable
private fun AlightRouteBadge(name: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(MochiTheme.colorScheme.primary, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = name,
            style = MochiTheme.textStyles.labelLarge,
            color = MochiTheme.colorScheme.onPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun AlightModeSelector(
    mode: AlightTriggerMode,
    onModeChange: (AlightTriggerMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.alight_mode_header),
            style = MochiTheme.textStyles.navTitle,
            color = MochiTheme.colorScheme.onSurface,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val items = AlightTriggerModeOrder.map { triggerMode ->
                MochiSegmentedItem(triggerMode, stringResource(alightTriggerModeLabelRes(triggerMode)))
            }.toImmutableList()
            MochiSegmentedControl(
                selected = mode,
                onValueChange = onModeChange,
                items = items,
                modifier = Modifier.testTag("alight/mode"),
            )
        }
    }
}

@Composable
private fun AlightToggleRow(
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
private fun ThresholdPickerSheet(
    picker: ThresholdPicker,
    alert: AlightAlert,
    onStopSelect: (Int) -> Unit,
    onMinuteSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberShownMochiSheetState()
    val isStops = picker == ThresholdPicker.STOPS
    val title = stringResource(
        if (isStops) R.string.alight_threshold_stops_title else R.string.alight_threshold_minutes_title,
    )
    val options = if (isStops) AlightStopThresholdOptions else AlightMinuteThresholdOptions
    val selected = if (isStops) alert.stopThreshold else alert.minuteThreshold
    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetContent {
            Text(
                text = title,
                style = MochiTheme.textStyles.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().testTag("alight/threshold-options")) {
                items(options, key = { it }) { value ->
                    val label = if (isStops) {
                        stringResource(R.string.alight_stop_option, value)
                    } else {
                        stringResource(R.string.alight_minute_option, value)
                    }
                    MochiListRow(
                        title = label,
                        checked = value == selected,
                        onClick = {
                            if (isStops) onStopSelect(value) else onMinuteSelect(value)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("alight/threshold-option/$value"),
                    )
                }
            }
        }
    }
}

// ── 创建态 ──────────────────────────────────────────────────────────────────────

/** 创建态:摘要卡(上车站→下车站)+ 跟踪车辆行 + 下车站行 + 校验说明 + 开启按钮。 */
@Composable
@Suppress("LongMethod", "LongParameterList") // 创建态装配与回调集中表达;默认项供 Preview / 截图复用
internal fun AlightCreateContent(
    state: AlightAlertUiState.Create,
    modifier: Modifier = Modifier,
    onSelectVehicle: (String) -> Unit = {},
    onSelectAlightStop: (String) -> Unit = {},
    onCreate: () -> Unit = {},
) {
    var showVehiclePicker by rememberSaveable { mutableStateOf(false) }
    var showAlightPicker by rememberSaveable { mutableStateOf(false) }
    val alightName = state.selectedAlightStop?.name ?: stringResource(R.string.alight_create_alight_pick)
    CompositionLocalProvider(LocalMochiListItemSpacing provides AlightItemSpacing) {
        LazyColumn(
            modifier = modifier.fillMaxSize().testTag("alight/create"),
            contentPadding = AlightContentPadding,
            verticalArrangement = Arrangement.spacedBy(AlightItemSpacing),
        ) {
            item(key = "summary") {
                AlightSummaryCard(
                    routeName = state.routeName,
                    boardingStopName = state.boardingStopName,
                    alightStopName = alightName,
                    hintText = stringResource(
                        if (state.canCreate) R.string.alight_create_ready else R.string.alight_create_hint,
                    ),
                    modifier = Modifier.testTag("alight/create/summary"),
                )
            }
            mochiListSection(key = "trip") {
                row(key = "vehicle") {
                    val canPick = state.vehicles.isNotEmpty()
                    MochiListRow(
                        title = stringResource(R.string.alight_create_vehicle_title),
                        subtitle = alightVehicleRowSubtitle(state),
                        enabled = canPick,
                        onClick = { if (canPick) showVehiclePicker = true },
                        chevron = canPick,
                        modifier = Modifier.testTag("alight/create/vehicle"),
                    )
                }
                row(key = "alight-stop") {
                    val canPick = state.alightStops.isNotEmpty()
                    val subtitle = state.selectedAlightStop?.name ?: stringResource(
                        if (state.alightStops.isEmpty()) {
                            R.string.alight_create_alight_empty
                        } else {
                            R.string.alight_create_alight_pick
                        },
                    )
                    MochiListRow(
                        title = stringResource(R.string.alight_create_alight_title),
                        subtitle = subtitle,
                        enabled = canPick,
                        onClick = { if (canPick) showAlightPicker = true },
                        chevron = canPick,
                        modifier = Modifier.testTag("alight/create/alight-stop"),
                    )
                }
            }
            item(key = "validation") {
                val blocker = state.blocker
                if (blocker != null && blocker != AlightCreateBlocker.VEHICLES_LOADING) {
                    Text(
                        text = stringResource(alightCreateBlockerTextRes(blocker)),
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                            .testTag("alight/create/validation"),
                    )
                }
            }
            item(key = "start") {
                MochiButton(
                    onClick = onCreate,
                    enabled = state.canCreate,
                    modifier = Modifier.fillMaxWidth().testTag("alight/create/start"),
                ) {
                    Text(stringResource(R.string.alight_create_start))
                }
            }
        }
    }
    if (showVehiclePicker) {
        AlightVehiclePickerSheet(
            vehicles = state.vehicles,
            boardingSeq = state.boardingSeq,
            selectedVehicleId = state.selectedVehicleId,
            onSelect = { id ->
                onSelectVehicle(id)
                showVehiclePicker = false
            },
            onDismiss = { showVehiclePicker = false },
        )
    }
    if (showAlightPicker) {
        AlightStopPickerSheet(
            stops = state.alightStops,
            boardingSeq = state.boardingSeq,
            selectedStopId = state.selectedAlightStopId,
            onSelect = { id ->
                onSelectAlightStop(id)
                showAlightPicker = false
            },
            onDismiss = { showAlightPicker = false },
        )
    }
}

@Composable
private fun alightVehicleRowSubtitle(state: AlightAlertUiState.Create): String {
    val vehicle = state.selectedVehicle
    return when {
        state.vehiclesLoading -> stringResource(R.string.alight_create_vehicle_loading)
        state.vehicles.isEmpty() -> stringResource(R.string.alight_create_vehicle_empty)
        vehicle == null -> stringResource(R.string.alight_create_vehicle_pick)
        else -> alightVehicleSummary(vehicle, state.boardingSeq)
    }
}

@Composable
private fun alightVehicleSummary(vehicle: BusOnRoute, boardingSeq: Int): String {
    val name = vehicle.label?.takeIf { it.isNotBlank() } ?: vehicle.vehicleId.raw
    val distance = when {
        vehicle.atStopSeq == boardingSeq -> stringResource(R.string.alight_create_vehicle_at_boarding)
        vehicle.atStopSeq < boardingSeq -> stringResource(
            R.string.alight_create_vehicle_before,
            abs(vehicle.atStopSeq - boardingSeq),
        )
        else -> stringResource(
            R.string.alight_create_vehicle_after,
            abs(vehicle.atStopSeq - boardingSeq),
        )
    }
    return stringResource(R.string.alight_create_vehicle_summary, name, distance)
}

private fun alightCreateBlockerTextRes(blocker: AlightCreateBlocker): Int = when (blocker) {
    AlightCreateBlocker.VEHICLES_LOADING -> R.string.alight_create_vehicle_loading
    AlightCreateBlocker.NO_VEHICLES -> R.string.alight_create_vehicle_empty
    AlightCreateBlocker.NO_ALIGHT_STOPS -> R.string.alight_create_alight_empty
    AlightCreateBlocker.NO_VEHICLE_SELECTED -> R.string.alight_create_missing_vehicle
    AlightCreateBlocker.NO_ALIGHT_STOP_SELECTED -> R.string.alight_create_missing_alight
}

@Composable
private fun AlightVehiclePickerSheet(
    vehicles: List<BusOnRoute>,
    boardingSeq: Int,
    selectedVehicleId: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetContent {
            Text(
                text = stringResource(R.string.alight_create_vehicle_title),
                style = MochiTheme.textStyles.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().testTag("alight/create/vehicle-options")) {
                items(vehicles, key = { it.vehicleId.raw }) { vehicle ->
                    MochiListRow(
                        title = vehicle.label?.takeIf { it.isNotBlank() } ?: vehicle.vehicleId.raw,
                        subtitle = alightVehicleSummary(vehicle, boardingSeq),
                        checked = vehicle.vehicleId.raw == selectedVehicleId,
                        onClick = { onSelect(vehicle.vehicleId.raw) },
                        modifier = Modifier.testTag("alight/create/vehicle/${vehicle.vehicleId.raw}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun AlightStopPickerSheet(
    stops: List<StopOnRoute>,
    boardingSeq: Int,
    selectedStopId: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetContent {
            Text(
                text = stringResource(R.string.alight_create_alight_title),
                style = MochiTheme.textStyles.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().testTag("alight/create/alight-options")) {
                items(stops, key = { it.stopId.raw }) { stop ->
                    MochiListRow(
                        title = stop.name,
                        subtitle = stringResource(
                            R.string.alight_create_alight_distance,
                            stop.seq - boardingSeq,
                        ),
                        checked = stop.stopId.raw == selectedStopId,
                        onClick = { onSelect(stop.stopId.raw) },
                        modifier = Modifier.testTag("alight/create/alight/${stop.stopId.raw}"),
                    )
                }
            }
        }
    }
}

// region Preview

@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AlightAlertCreatePreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AlightAlertScaffold {
                AlightCreateContent(state = previewAlightCreateState())
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AlightAlertActivePreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AlightAlertScaffold {
                AlightTripContent(alert = previewAlightAlert(), hint = AlightHint.Both(3, 8))
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AlightAlertFinishedPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AlightAlertScaffold {
                AlightTripContent(
                    alert = previewAlightAlert(status = AlightAlertStatus.FINISHED),
                    hint = AlightHint.Waiting,
                )
            }
        }
    }
}

internal fun previewAlightAlert(status: AlightAlertStatus = AlightAlertStatus.ACTIVE): AlightAlert = AlightAlert(
    id = 1,
    routeId = "r-1",
    routeName = "B737",
    directionId = "d-1",
    vehicleId = "v-1",
    boardingStopId = "s-1",
    boardingStopName = "科技园总站",
    alightStopId = "s-5",
    alightStopName = "深大地铁站",
    mode = AlightTriggerMode.STOPS,
    stopThreshold = 2,
    minuteThreshold = 3,
    vibrate = true,
    showOnLockScreen = true,
    createdAtMs = 1_700_000_000_000L,
    status = status,
)

internal fun previewAlightCreateState(): AlightAlertUiState.Create = AlightAlertUiState.Create(
    routeName = "B737",
    boardingStopName = "科技园总站",
    boardingSeq = 0,
    alightStops = listOf(
        StopOnRoute(StopId("s-2"), "科技园②站", 1),
        StopOnRoute(StopId("s-3"), "高新园地铁站", 2),
        StopOnRoute(StopId("s-4"), "科苑北站", 3),
        StopOnRoute(StopId("s-5"), "深大地铁站", 4),
    ),
    selectedAlightStopId = "s-5",
    vehicles = listOf(
        BusOnRoute(
            vehicleId = VehicleId("v-1"),
            label = "K1",
            atStopSeq = 1,
            status = VehicleStatus.MOVING,
        ),
        BusOnRoute(
            vehicleId = VehicleId("v-2"),
            label = "K2",
            atStopSeq = 4,
            status = VehicleStatus.MOVING,
        ),
    ),
    selectedVehicleId = "v-1",
    vehiclesLoading = false,
)

// endregion
