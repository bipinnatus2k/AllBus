package io.allbus.feature.alert

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.alerting.CommuteRoute
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.designsystem.theme.BrandOrange40
import io.allbus.core.designsystem.theme.BrandOrange80
import io.allbus.core.designsystem.theme.Green40
import io.allbus.core.designsystem.theme.Green80
import io.allbus.core.designsystem.theme.Purple40
import io.allbus.core.designsystem.theme.Purple80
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
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/**
 * 通勤任务编辑页(工单 14,照设计稿「定时通勤推送」):
 * 开关卡(定时通勤推送) / 推送时间行(重复标签 + 时分,点击选时间) / 重复分段(居中紧凑) /
 * 推送内容三开关卡 / 推送线路卡(彩色徽章 + 线路名 + 圆形勾选)。
 *
 * 站点不再在页面选择:任务就绪且 stop 为空时由 ViewModel 自动绑定第一个收藏站点;
 * 没有收藏站点时保持校验禁用并提示先关注站点。
 * 保存方式:显式「保存」按钮(底部),不自动保存;校验不通过禁用。
 */
@Composable
@Suppress("LongMethod") // 屏级装配:开关/时间/重复/内容/线路五组集中表达,拆分只增加跳转成本
fun CommuteTaskEditScreen(
    viewModel: CommuteTaskEditViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showTimePicker by remember { mutableStateOf(false) }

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
                    row(key = "enabled-row") {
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

                // 推送时间组:值 = 重复标签 + 时分;点击选择时/分
                mochiListSection(key = "time") {
                    row(key = "time-row") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_time),
                            value = commuteTimeValue(draft),
                            onClick = { showTimePicker = true },
                            chevron = true,
                            modifier = Modifier.testTag("commute/edit/time-row"),
                        )
                    }
                }

                // 重复分段:标题 + 居中紧凑分段
                item(key = "repeat") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CommuteSectionHeader(stringResource(R.string.commute_edit_repeat_header))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CommuteSegmented(
                                labels = CommuteRepeatOrder.map { stringResource(commuteRepeatLabelRes(it)) },
                                selectedIndex = CommuteRepeatOrder.indexOf(draft.repeat),
                                onSelect = { index ->
                                    viewModel.update { it.copy(repeat = CommuteRepeatOrder[index]) }
                                },
                                modifier = Modifier.testTag("commute/edit/repeat"),
                            )
                        }
                    }
                }

                // 推送内容:三开关直接一张卡(设计稿无分组标题与说明行)
                mochiListSection(key = "content") {
                    row(key = "arrivals") {
                        ContentToggleRow(
                            title = stringResource(R.string.commute_edit_push_arrivals),
                            checked = draft.pushArrivals,
                            testTag = "commute/edit/push-arrivals",
                            onCheckedChange = { v ->
                                viewModel.update { it.copy(pushArrivals = v) }
                            },
                        )
                    }
                    row(key = "first-last") {
                        ContentToggleRow(
                            title = stringResource(R.string.commute_edit_push_first_last),
                            checked = draft.pushFirstLast,
                            testTag = "commute/edit/push-first-last",
                            onCheckedChange = { v ->
                                viewModel.update { it.copy(pushFirstLast = v) }
                            },
                        )
                    }
                    row(key = "service-changes") {
                        ContentToggleRow(
                            title = stringResource(R.string.commute_edit_push_service_changes),
                            checked = draft.pushServiceChanges,
                            testTag = "commute/edit/push-service-changes",
                            onCheckedChange = { v ->
                                viewModel.update { it.copy(pushServiceChanges = v) }
                            },
                        )
                    }
                }

                // 推送线路(多选,收藏里的线路条目;彩色徽章 + 线路名 + 圆形勾选)
                item(key = "routes") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CommuteSectionHeader(stringResource(R.string.commute_edit_routes_header))
                        if (state.favoriteRoutes.isEmpty()) {
                            Text(
                                text = stringResource(R.string.commute_edit_routes_none),
                                style = MochiTheme.textStyles.bodyMedium,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                                    .testTag("commute/edit/routes-empty"),
                            )
                        } else {
                            CommuteRouteList(
                                routes = state.favoriteRoutes,
                                selectedRoutes = draft.routes,
                                onToggle = { route ->
                                    viewModel.update { current ->
                                        val next = if (current.routes.any { it.routeId == route.routeId }) {
                                            current.routes.filterNot { it.routeId == route.routeId }
                                        } else {
                                            current.routes + route
                                        }
                                        current.copy(routes = next)
                                    }
                                },
                            )
                        }
                    }
                }

                // 保存 / 删除(无收藏站点时提示先关注站点)
                item(key = "actions") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (!draft.canSave) {
                            val validationRes = if (draft.stopId.isNullOrBlank() || draft.stopName.isNullOrBlank()) {
                                R.string.commute_edit_stop_none
                            } else {
                                R.string.commute_edit_validation
                            }
                            Text(
                                text = stringResource(validationRes),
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
}

@Composable
private fun commuteTimeValue(draft: CommuteTaskDraft): String {
    val repeatLabel = stringResource(commuteRepeatLabelRes(draft.repeat))
    return stringResource(R.string.commute_summary_format, repeatLabel, formatCommuteTime(draft.hour, draft.minute))
}

@Composable
private fun CommuteSectionHeader(text: String) {
    Text(
        text = text,
        style = MochiTheme.textStyles.navTitle,
        color = MochiTheme.colorScheme.onSurface,
    )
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

@Composable
private fun CommuteRouteList(
    routes: List<CommuteRoute>,
    selectedRoutes: List<CommuteRoute>,
    onToggle: (CommuteRoute) -> Unit,
) {
    MochiListCard(Modifier.fillMaxWidth(), showDividers = false) {
        Column {
            routes.forEachIndexed { index, route ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(0.5.dp)
                            .background(MochiTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    )
                }
                val selected = selectedRoutes.any { it.routeId == route.routeId }
                CommuteRouteRow(
                    route = route,
                    index = index,
                    selected = selected,
                    onClick = { onToggle(route) },
                )
            }
        }
    }
}

@Composable
private fun CommuteRouteRow(
    route: CommuteRoute,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("commute/edit/route/${route.routeId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CommuteRouteBadge(routeName = route.name, index = index)
        Text(
            text = stringResource(R.string.commute_edit_route_name, route.name),
            style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Medium),
            color = MochiTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        CommuteRouteCheck(selected)
    }
}

/** 线路徽章:按列表顺序轮换主色/橙/绿/紫;浅/深色各取可读档位。 */
@Composable
private fun CommuteRouteBadge(routeName: String, index: Int) {
    val accent = commuteRouteAccent(index)
    val shape = remember { MochiRoundedRectangle(8.dp) }
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 58.dp, minHeight = 24.dp)
            .background(accent.copy(alpha = 0.14f), shape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = routeName,
            style = MochiTheme.textStyles.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = accent,
            maxLines = 1,
        )
    }
}

@Composable
private fun commuteRouteAccent(index: Int): Color {
    val dark = MochiTheme.colorScheme.isDark
    return when (index % 4) {
        0 -> MochiTheme.colorScheme.primary
        1 -> if (dark) BrandOrange80 else BrandOrange40
        2 -> if (dark) Green80 else Green40
        else -> if (dark) Purple80 else Purple40
    }
}

/** 选中态圆形勾选:选中=主色实心圆 + 白勾,未选=空心描边圆。 */
@Composable
private fun CommuteRouteCheck(selected: Boolean) {
    val primary = MochiTheme.colorScheme.primary
    val borderColor = if (selected) primary else MochiTheme.colorScheme.outlineVariant
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(if (selected) primary else Color.Transparent)
            .border(1.5.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            MochiIonicon(
                name = "checkmark",
                size = 14.dp,
                tint = MochiTheme.colorScheme.onPrimary,
                optical = false,
            )
        }
    }
}

/**
 * 推送时间两列选择:时(00..23)与分(00..59)各一列滚动列表。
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
                        title = "%02d".format(value),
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
@Suppress("LongMethod") // 与真实编辑页同构的五组装配,拆分只增加跳转成本
internal fun CommuteTaskEditContentPreview(
    draft: CommuteTaskDraft,
    favoriteRoutes: List<CommuteRoute>,
) {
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
                    row(key = "enabled-row") {
                        MochiListRow(
                            title = stringResource(R.string.commute_tasks_title),
                            trailing = { MochiSwitch(checked = draft.enabled, onCheckedChange = {}) },
                        )
                    }
                }
                mochiListSection(key = "time") {
                    row(key = "time-row") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_time),
                            value = commuteTimeValue(draft),
                            chevron = true,
                        )
                    }
                }
                item(key = "repeat") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CommuteSectionHeader(stringResource(R.string.commute_edit_repeat_header))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CommuteSegmented(
                                labels = CommuteRepeatOrder.map { stringResource(commuteRepeatLabelRes(it)) },
                                selectedIndex = CommuteRepeatOrder.indexOf(draft.repeat),
                                onSelect = {},
                            )
                        }
                    }
                }
                mochiListSection(key = "content") {
                    row(key = "arrivals") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_arrivals),
                            trailing = { MochiSwitch(checked = draft.pushArrivals, onCheckedChange = {}) },
                        )
                    }
                    row(key = "first-last") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_first_last),
                            trailing = { MochiSwitch(checked = draft.pushFirstLast, onCheckedChange = {}) },
                        )
                    }
                    row(key = "service-changes") {
                        MochiListRow(
                            title = stringResource(R.string.commute_edit_push_service_changes),
                            trailing = {
                                MochiSwitch(checked = draft.pushServiceChanges, onCheckedChange = {})
                            },
                        )
                    }
                }
                item(key = "routes") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CommuteSectionHeader(stringResource(R.string.commute_edit_routes_header))
                        CommuteRouteList(
                            routes = favoriteRoutes,
                            selectedRoutes = draft.routes,
                            onToggle = {},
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
