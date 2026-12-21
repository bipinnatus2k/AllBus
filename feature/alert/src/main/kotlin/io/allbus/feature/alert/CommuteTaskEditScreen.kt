package io.allbus.feature.alert

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.alerting.CommuteRoute
import io.allbus.core.alerting.CommuteTask
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.theme.MochiTheme

/**
 * 通勤任务编辑页(工单 14,照设计稿「定时通勤推送」;
 * 分组间距与留白常量见 CommuteTasksScreen):
 * 开关组(定时通勤推送) / 推送时间行(点击选时分) / 重复分段(每天/工作日/仅一次) /
 * 推送内容三开关(到站/首末班/运营变动 + S5 说明) / 推送站点(单选,来自收藏) /
 * 推送线路(多选,来自收藏)。
 *
 * 保存方式:显式「保存」按钮(底部),不自动保存;校验不通过(未选站点或未选线路)禁用。
 * 编辑已有任务时显示删除入口,删除后返回列表。
 */
@Composable
@Suppress("LongMethod") // 屏级装配:开关/时间/重复/内容/站点/线路六组集中表达,拆分只增加跳转成本(与 SettingsScreen 同口径)
fun CommuteTaskEditScreen(
    viewModel: CommuteTaskEditViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showTimePicker by remember { mutableStateOf(false) }
    var showStopPicker by remember { mutableStateOf(false) }
    // mochiListSection 非组合上下文,header 字符串先在外面解析(库内既有写法)。
    val contentHeader = stringResource(R.string.commute_edit_content_header)
    val stopHeader = stringResource(R.string.commute_edit_stop_header)
    val routesHeader = stringResource(R.string.commute_edit_routes_header)

    AppScaffold(
        modifier = modifier,
        title = stringResource(R.string.commute_tasks_title),
        navigationIcon = {
            MochiBarIconButton(onClick = onNavigateUp) {
                MochiIonicon(name = "chevron-back", contentDescription = null)
            }
        },
    ) {
        if (!state.loaded) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) { Text(text = stringResource(R.string.commute_tasks_title)) }
            return@AppScaffold
        }
        if (state.notFound) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) { Text(text = stringResource(R.string.commute_edit_not_found)) }
            return@AppScaffold
        }
        val draft = state.draft
        CompositionLocalProvider(LocalMochiListItemSpacing provides 12.dp) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("commute/edit"),
                contentPadding = commuteBottomPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 开关组:定时通勤推送(enabled)
                mochiListSection(key = "enabled") {
                    item(key = "enabled-row") {
                        MochiListRow(
                            title = stringResource(R.string.commute_tasks_title),
                            modifier = Modifier.testTag("commute/edit/enabled-row"),
                            trailing = {
                                MochiSwitch(
                                    checked = draft.enabled,
                                    onCheckedChange = { v ->
                                        viewModel.update { it.copy(enabled = v) }
                                    },
                                    modifier = Modifier.testTag("commute/edit/enabled-switch"),
                                )
                            },
                        )
                    }
                }

                // 推送时间组:显示 HH:mm,点击选择时/分
                mochiListSection(key = "time") {
                    item(key = "time-row") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_time),
                            subtitle = formatCommuteTime(draft.hour, draft.minute),
                            onClick = { showTimePicker = true },
                            chevron = true,
                            modifier = Modifier.testTag("commute/edit/time-row"),
                        )
                    }
                }

                // 重复分段
                item(key = "repeat") {
                    Text(
                        text = stringResource(R.string.commute_edit_repeat_header),
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp, start = 4.dp),
                    )
                    CommuteSegmented(
                        labels = CommuteRepeatOrder.map { stringResource(commuteRepeatLabelRes(it)) },
                        selectedIndex = CommuteRepeatOrder.indexOf(draft.repeat),
                        onSelect = { index ->
                            viewModel.update { it.copy(repeat = CommuteRepeatOrder[index]) }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("commute/edit/repeat"),
                    )
                }

                // 推送内容组:三个开关 + S5 说明
                mochiListSection(
                    key = "content",
                    header = contentHeader,
                ) {
                    item(key = "arrivals") {
                        ContentToggleRow(
                            title = stringResource(R.string.commute_edit_push_arrivals),
                            checked = draft.pushArrivals,
                            testTag = "commute/edit/push-arrivals",
                            onCheckedChange = { v ->
                                viewModel.update { it.copy(pushArrivals = v) }
                            },
                        )
                    }
                    item(key = "first-last") {
                        ContentToggleRow(
                            title = stringResource(R.string.commute_edit_push_first_last),
                            checked = draft.pushFirstLast,
                            testTag = "commute/edit/push-first-last",
                            onCheckedChange = { v ->
                                viewModel.update { it.copy(pushFirstLast = v) }
                            },
                        )
                    }
                    item(key = "service-changes") {
                        ContentToggleRow(
                            title = stringResource(R.string.commute_edit_push_service_changes),
                            checked = draft.pushServiceChanges,
                            testTag = "commute/edit/push-service-changes",
                            onCheckedChange = { v ->
                                viewModel.update { it.copy(pushServiceChanges = v) }
                            },
                        )
                    }
                    item(key = "service-hint") {
                        Text(
                            text = stringResource(R.string.commute_edit_service_hint),
                            style = MochiTheme.textStyles.subhead,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
                                .testTag("commute/edit/service-hint"),
                        )
                    }
                }

                // 推送站点(单选,收藏里的站点条目)
                mochiListSection(
                    key = "stop",
                    header = stopHeader,
                ) {
                    item(key = "stop-row") {
                        if (state.favoriteStops.isEmpty()) {
                            Text(
                                text = stringResource(R.string.commute_edit_stop_none),
                                style = MochiTheme.textStyles.bodyMedium,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
                                    .testTag("commute/edit/stop-empty"),
                            )
                        } else {
                            MochiListRow(
                                title = draft.stopName
                                    ?: stringResource(R.string.commute_edit_stop_pick),
                                onClick = { showStopPicker = true },
                                chevron = true,
                                modifier = Modifier.testTag("commute/edit/stop-row"),
                            )
                        }
                    }
                }

                // 推送线路(多选,收藏里的线路条目;照设计:已勾选/未勾选卡)
                mochiListSection(
                    key = "routes",
                    header = routesHeader,
                ) {
                    if (state.favoriteRoutes.isEmpty()) {
                        item(key = "routes-empty") {
                            Text(
                                text = stringResource(R.string.commute_edit_routes_none),
                                style = MochiTheme.textStyles.bodyMedium,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
                                    .testTag("commute/edit/routes-empty"),
                            )
                        }
                    } else {
                        items(state.favoriteRoutes, key = { it.routeId }) { route ->
                            val selected = draft.routes.any { it.routeId == route.routeId }
                            MochiListRow(
                                title = route.name,
                                checked = selected,
                                onClick = {
                                    viewModel.update { current ->
                                        val next = if (selected) {
                                            current.routes.filterNot { it.routeId == route.routeId }
                                        } else {
                                            current.routes + route
                                        }
                                        current.copy(routes = next)
                                    }
                                },
                                modifier = Modifier.testTag("commute/edit/route/${route.routeId}"),
                            )
                        }
                    }
                }

                // 保存 / 删除
                item(key = "actions") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (!draft.canSave) {
                            Text(
                                text = stringResource(R.string.commute_edit_validation),
                                style = MochiTheme.textStyles.subhead,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                                    .testTag("commute/edit/validation"),
                            )
                        }
                        MochiButton(
                            onClick = {
                                scope.launch {
                                    if (viewModel.save()) onNavigateUp()
                                }
                            },
                            enabled = draft.canSave,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("commute/edit/save"),
                        ) {
                            Text(stringResource(R.string.commute_edit_save))
                        }
                        if (draft.id != 0L) {
                            MochiButton(
                                onClick = {
                                    scope.launch {
                                        viewModel.delete()
                                        onNavigateUp()
                                    }
                                },
                                style = MochiButtonStyle.Text,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .testTag("commute/edit/delete"),
                            ) {
                                Text(stringResource(R.string.commute_edit_delete))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTimePicker) {
        CommuteTimePickerSheet(
            hour = state.draft.hour,
            minute = state.draft.minute,
            onSave = { h, m ->
                viewModel.update { it.copy(hour = h, minute = m) }
                showTimePicker = false
            },
            onDismiss = { showTimePicker = false },
        )
    }
    if (showStopPicker) {
        CommuteStopPickerSheet(
            stops = state.favoriteStops,
            selectedStopId = state.draft.stopId,
            onSelect = { entry ->
                viewModel.update {
                    it.copy(stopId = entry.refId, stopName = entry.name, site = entry.site)
                }
                showStopPicker = false
            },
            onDismiss = { showStopPicker = false },
        )
    }
}

@Composable
private fun ContentToggleRow(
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

/**
 * 推送时间两列选择:时(00..23)与分(00,05,...,55 或 00..59)各一列滚动列表。
 * mochi 无时间选择器,故用简洁的两列数字单选完成(工单允许此形态)。
 */
@Composable
private fun CommuteTimePickerSheet(
    hour: Int,
    minute: Int,
    onSave: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var pickedHour by remember(hour) { mutableIntStateOf(hour) }
    var pickedMinute by remember(minute) { mutableIntStateOf(minute) }
    var editingHour by remember { mutableStateOf(true) }
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetContent {
            Text(
                text = stringResource(R.string.commute_edit_push_time),
                style = MochiTheme.textStyles.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MochiListRow(
                    title = stringResource(R.string.commute_edit_time_hour),
                    subtitle = formatCommuteTime(pickedHour, pickedMinute),
                    checked = editingHour,
                    onClick = { editingHour = true },
                    modifier = Modifier.weight(1f).testTag("commute/edit/time-hour-toggle"),
                )
                MochiListRow(
                    title = stringResource(R.string.commute_edit_time_minute),
                    subtitle = formatCommuteTime(pickedHour, pickedMinute),
                    checked = !editingHour,
                    onClick = { editingHour = false },
                    modifier = Modifier.weight(1f).testTag("commute/edit/time-minute-toggle"),
                )
            }
            val options = if (editingHour) (0..23).toList() else (0..59).toList()
            LazyColumn(
                Modifier.fillMaxWidth().padding(top = 8.dp).testTag("commute/edit/time-options"),
            ) {
                items(options, key = { it }) { value ->
                    val selected = if (editingHour) value == pickedHour else value == pickedMinute
                    MochiListRow(
                        title = if (editingHour) {
                            "%02d".format(value)
                        } else {
                            "%02d".format(value)
                        },
                        checked = selected,
                        onClick = {
                            if (editingHour) pickedHour = value else pickedMinute = value
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                ) { Text(stringResource(R.string.alert_config_cancel)) }
                MochiButton(onClick = { onSave(pickedHour, pickedMinute) }) {
                    Text(stringResource(R.string.commute_edit_time_save))
                }
            }
        }
    }
}

/** 推送站点选择(单选):点击即回写 stopId/stopName/site 并关闭。 */
@Composable
private fun CommuteStopPickerSheet(
    stops: List<FavoriteEntry>,
    selectedStopId: String?,
    onSelect: (FavoriteEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetContent {
            Text(
                text = stringResource(R.string.commute_edit_stop_header),
                style = MochiTheme.textStyles.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth()) {
                items(stops, key = { it.refId }) { entry ->
                    MochiListRow(
                        title = entry.name,
                        checked = entry.refId == selectedStopId,
                        onClick = { onSelect(entry) },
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
private fun CommuteTaskEditPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CommuteTaskEditContentPreview(
                draft = CommuteTaskDraft.fromTask(previewCommuteTasks().first()),
                favoriteRoutes = previewFavoriteRoutes(),
            )
        }
    }
}

/** 编辑页纯展示版(Preview/截图共用;真实屏走 VM 状态)。 */
@Composable
@Suppress("LongMethod") // 与真实编辑页同构的六组装配,拆分只增加跳转成本
internal fun CommuteTaskEditContentPreview(
    draft: CommuteTaskDraft,
    favoriteRoutes: List<CommuteRoute>,
) {
    // mochiListSection 非组合上下文,header 字符串先在外面解析(库内既有写法)。
    val contentHeader = stringResource(R.string.commute_edit_content_header)
    val stopHeader = stringResource(R.string.commute_edit_stop_header)
    val routesHeader = stringResource(R.string.commute_edit_routes_header)
    AppScaffold(
        title = stringResource(R.string.commute_tasks_title),
        navigationIcon = {
            MochiBarIconButton(onClick = {}) {
                MochiIonicon(name = "chevron-back", contentDescription = null)
            }
        },
    ) {
        CompositionLocalProvider(LocalMochiListItemSpacing provides 12.dp) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = commuteBottomPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                mochiListSection(key = "enabled") {
                    item(key = "enabled-row") {
                        MochiListRow(
                            title = stringResource(R.string.commute_tasks_title),
                            trailing = { MochiSwitch(checked = draft.enabled, onCheckedChange = {}) },
                        )
                    }
                }
                mochiListSection(key = "time") {
                    item(key = "time-row") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_time),
                            subtitle = formatCommuteTime(draft.hour, draft.minute),
                            chevron = true,
                        )
                    }
                }
                item(key = "repeat") {
                    Text(
                        text = stringResource(R.string.commute_edit_repeat_header),
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp, start = 4.dp),
                    )
                    CommuteSegmented(
                        labels = CommuteRepeatOrder.map { stringResource(commuteRepeatLabelRes(it)) },
                        selectedIndex = CommuteRepeatOrder.indexOf(draft.repeat),
                        onSelect = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                mochiListSection(
                    key = "content",
                    header = contentHeader,
                ) {
                    item(key = "arrivals") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_arrivals),
                            trailing = { MochiSwitch(checked = draft.pushArrivals, onCheckedChange = {}) },
                        )
                    }
                    item(key = "first-last") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_first_last),
                            trailing = { MochiSwitch(checked = draft.pushFirstLast, onCheckedChange = {}) },
                        )
                    }
                    item(key = "service-changes") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_service_changes),
                            trailing = {
                                MochiSwitch(checked = draft.pushServiceChanges, onCheckedChange = {})
                            },
                        )
                    }
                    item(key = "service-hint") {
                        Text(
                            text = stringResource(R.string.commute_edit_service_hint),
                            style = MochiTheme.textStyles.subhead,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                        )
                    }
                }
                mochiListSection(
                    key = "stop",
                    header = stopHeader,
                ) {
                    item(key = "stop-row") {
                        MochiListRow(
                            title = draft.stopName ?: stringResource(R.string.commute_edit_stop_pick),
                            chevron = true,
                        )
                    }
                }
                mochiListSection(
                    key = "routes",
                    header = routesHeader,
                ) {
                    items(favoriteRoutes, key = { it.routeId }) { route ->
                        MochiListRow(
                            title = route.name,
                            checked = draft.routes.any { it.routeId == route.routeId },
                        )
                    }
                }
                item(key = "save") {
                    MochiButton(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.commute_edit_save))
                    }
                }
            }
        }
    }
}

internal fun previewFavoriteStops(): List<FavoriteEntry> = listOf(
    FavoriteEntry(type = FavoriteKind.STOP, refId = "s-1", name = "科技园②站"),
    FavoriteEntry(type = FavoriteKind.STOP, refId = "s-2", name = "深大地铁站"),
)

internal fun previewFavoriteRoutes(): List<CommuteRoute> = listOf(
    CommuteRoute("r-1", "B737"),
    CommuteRoute("r-2", "M245"),
    CommuteRoute("r-3", "E19"),
)

// endregion
