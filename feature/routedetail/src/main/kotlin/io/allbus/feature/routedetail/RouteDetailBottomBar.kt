package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.mochiNavOccluder
import ui.feice.mochi.theme.MochiTheme

/**
 * 「更多」溢出菜单项(本工单内置视图切换/钉选小组件;工单 13 等追加项经
 * [RouteDetailBottomBar] 的 extraMoreItems 传入,不改底栏键位)。
 */
data class RouteDetailMoreItem(
    val label: String,
    val iconName: String,
    val onClick: () -> Unit,
)

/** 底栏单键动作(纯图标、无文字标签;contentDescription 同时服务无障碍与读屏/测试)。 */
data class DetailBarAction(
    val iconName: String,
    val contentDescription: String,
    val testTag: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
)

/**
 * 详情/地图共用浮动底栏容器:纯图标胶囊行,自动让出导航栏与左右 16dp 边距。
 * 实心材质下画纯色胶囊,玻璃主题下由 mochi 栏按钮自动取玻璃;窗口 inset 由调用方决定。
 */
@Composable
fun DetailFloatingBar(
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets.navigationBars,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .mochiNavOccluder()
            .windowInsetsPadding(windowInsets)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = horizontalArrangement,
        content = content,
    )
}

/** 纯图标动作组:多项共用胶囊;单键且 [circleWhenSingle] 时为独立圆钮(设计稿「换向」)。 */
@Composable
fun DetailActionGroup(
    actions: List<DetailBarAction>,
    modifier: Modifier = Modifier,
    circleWhenSingle: Boolean = false,
) {
    if (actions.isEmpty()) return
    if (circleWhenSingle && actions.size == 1) {
        val action = actions.single()
        MochiBarIconButton(
            onClick = action.onClick,
            modifier = modifier.testTag(action.testTag).semantics { contentDescription = action.contentDescription },
            enabled = action.enabled,
        ) {
            DetailBarIcon(action.iconName)
        }
        return
    }
    MochiBarGroup(modifier = modifier) {
        actions.forEach { action ->
            MochiBarGroupItem(
                onClick = action.onClick,
                modifier = Modifier
                    .testTag(action.testTag)
                    .semantics { contentDescription = action.contentDescription },
                enabled = action.enabled,
            ) {
                DetailBarIcon(action.iconName)
            }
        }
    }
}

@Composable
private fun DetailBarIcon(iconName: String) {
    MochiIonicon(
        name = iconName,
        contentDescription = null,
        tint = MochiTheme.colorScheme.onSurface,
        size = 20.dp,
    )
}

/** 溢出菜单壳:MochiSheet 列表项,详情与地图屏共用。 */
@Composable
fun DetailMoreMenuSheet(
    title: String,
    items: List<RouteDetailMoreItem>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss, modifier = modifier) {
        MochiSheetHeader(title = title)
        MochiSheetContent {
            MochiListSection {
                items.forEach { item ->
                    MochiListRow(
                        title = item.label,
                        leading = {
                            MochiIonicon(
                                name = item.iconName,
                                contentDescription = null,
                                tint = MochiTheme.colorScheme.primary,
                            )
                        },
                        leadingStyle = MochiListLeadingStyle.Symbol,
                        onClick = {
                            onDismiss()
                            item.onClick()
                        },
                    )
                }
            }
        }
    }
}

/**
 * 线路底部操作栏(D5 键位,设计 166:167):左侧胶囊「时刻表 / 提醒 / 更多」+ 右侧独立圆形「换向」,
 * 纯图标无文字标签。「更多」打开溢出菜单(收纳视图切换与钉选小组件,地图屏可只保留 extraMoreItems);
 * 窗口 inset 由外层 AppScaffold 统一让出,默认传 0 避免双重避让。
 */
@Composable
fun RouteDetailBottomBar(
    isVerticalView: Boolean,
    onOpenSchedule: () -> Unit,
    onOpenAlert: () -> Unit,
    onToggleView: () -> Unit,
    onPinWidget: () -> Unit,
    onSwitchDirection: () -> Unit,
    modifier: Modifier = Modifier,
    extraMoreItems: List<RouteDetailMoreItem> = emptyList(),
    windowInsets: WindowInsets = WindowInsets(0),
    /** 是否在「更多」菜单中放入默认的视图切换/钉选小组件项;地图屏传 false 自定菜单项。 */
    includeDefaultMoreItems: Boolean = true,
) {
    var moreExpanded by rememberSaveable { mutableStateOf(false) }
    val viewLabel = stringResource(
        if (isVerticalView) R.string.route_bar_view_horizontal else R.string.route_bar_view_vertical,
    )
    val pinLabel = stringResource(R.string.route_menu_pin)
    val scheduleLabel = stringResource(R.string.route_bar_schedule)
    val alertLabel = stringResource(R.string.route_bar_alert)
    val moreLabel = stringResource(R.string.route_bar_more)
    val directionLabel = stringResource(R.string.route_bar_direction)
    val defaultItems = if (includeDefaultMoreItems) {
        listOf(
            RouteDetailMoreItem(
                label = viewLabel,
                iconName = if (isVerticalView) "grid" else "list",
                onClick = onToggleView,
            ),
            RouteDetailMoreItem(label = pinLabel, iconName = "add-circle", onClick = onPinWidget),
        )
    } else {
        emptyList()
    }
    val menuActions = defaultItems + extraMoreItems

    DetailFloatingBar(
        modifier = modifier.testTag("route/bottom-toolbar"),
        windowInsets = windowInsets,
    ) {
        DetailActionGroup(
            actions = listOf(
                DetailBarAction(
                    iconName = "time",
                    contentDescription = scheduleLabel,
                    testTag = "route/bar-schedule",
                    onClick = onOpenSchedule,
                ),
                DetailBarAction(
                    iconName = "notifications",
                    contentDescription = alertLabel,
                    testTag = "route/bar-alert",
                    onClick = onOpenAlert,
                ),
                DetailBarAction(
                    iconName = "ellipsis-horizontal",
                    contentDescription = moreLabel,
                    testTag = "route/bar-more",
                    onClick = { moreExpanded = true },
                ),
            ),
        )
        Spacer(Modifier.weight(1f))
        DetailActionGroup(
            actions = listOf(
                DetailBarAction(
                    iconName = "swap-horizontal",
                    contentDescription = directionLabel,
                    testTag = "route/bar-direction",
                    onClick = onSwitchDirection,
                ),
            ),
            circleWhenSingle = true,
        )
    }
    if (moreExpanded) {
        DetailMoreMenuSheet(
            title = moreLabel,
            items = menuActions,
            onDismiss = { moreExpanded = false },
        )
    }
}

/** 底部操作栏两态:左胶囊时刻表/提醒/更多 + 右圆换向,菜单文案随横/纵视图变化。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteDetailBottomBarPreview() {
    AllBusTheme(isDynamicColor = false) {
        Column {
            RouteDetailBottomBar(
                isVerticalView = false,
                onOpenSchedule = {},
                onOpenAlert = {},
                onToggleView = {},
                onPinWidget = {},
                onSwitchDirection = {},
            )
            RouteDetailBottomBar(
                isVerticalView = true,
                onOpenSchedule = {},
                onOpenAlert = {},
                onToggleView = {},
                onPinWidget = {},
                onSwitchDirection = {},
            )
        }
    }
}
