package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiFloatingToolbar
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

private val BottomBarItemWidth = 84.dp

/**
 * 「更多」溢出菜单项(本工单内置视图切换/钉选小组件;工单 13 等追加项经
 * [RouteDetailBottomBar] 的 extraMoreItems 传入,不改底栏键位)。
 */
data class RouteDetailMoreItem(
    val label: String,
    val iconName: String,
    val onClick: () -> Unit,
)

/**
 * 底部操作栏(D5 键位):时刻表 / 提醒 / 更多 / 换向,直接使用组件库的
 * [MochiFloatingToolbar](iOS 26 浮动工具栏)。「更多」打开真实溢出菜单
 * ([MochiSheet] 列表项),收纳原底栏的视图切换与钉选小组件(功能保留);
 * 窗口 inset 由外层 AppScaffold 统一让出,这里传 0 避免双重避让。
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
) {
    var moreExpanded by rememberSaveable { mutableStateOf(false) }
    val viewLabel = stringResource(
        if (isVerticalView) R.string.route_bar_view_horizontal else R.string.route_bar_view_vertical,
    )
    val pinLabel = stringResource(R.string.route_menu_pin)
    val moreLabel = stringResource(R.string.route_bar_more)
    val menuActions = listOf(
        RouteDetailMoreItem(
            label = viewLabel,
            iconName = if (isVerticalView) "grid" else "list",
            onClick = onToggleView,
        ),
        RouteDetailMoreItem(label = pinLabel, iconName = "add-circle", onClick = onPinWidget),
    ) + extraMoreItems

    MochiFloatingToolbar(
        modifier = modifier
            .fillMaxWidth()
            .testTag("route/bottom-toolbar"),
        windowInsets = WindowInsets(0),
    ) {
        BottomBarItem(
            iconName = "time",
            label = stringResource(R.string.route_bar_schedule),
            tag = "route/bar-schedule",
            onClick = onOpenSchedule,
        )
        BottomBarItem(
            iconName = "notifications",
            label = stringResource(R.string.route_bar_alert),
            tag = "route/bar-alert",
            onClick = onOpenAlert,
        )
        BottomBarItem(
            iconName = "ellipsis-horizontal",
            label = moreLabel,
            tag = "route/bar-more",
            onClick = { moreExpanded = true },
        )
        BottomBarItem(
            iconName = "swap-horizontal",
            label = stringResource(R.string.route_bar_direction),
            tag = "route/bar-direction",
            onClick = onSwitchDirection,
        )
    }
    if (moreExpanded) {
        MoreMenuSheet(
            title = moreLabel,
            actions = menuActions,
            onDismiss = { moreExpanded = false },
        )
    }
}

@Composable
private fun RowScope.BottomBarItem(
    iconName: String,
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    MochiBarGroupItem(
        onClick = onClick,
        modifier = Modifier.testTag(tag),
        width = BottomBarItemWidth,
    ) {
        BottomBarContent(iconName = iconName, label = label, modifier = Modifier.width(BottomBarItemWidth))
    }
}

@Composable
private fun BottomBarContent(
    iconName: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val contentColor = MochiTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        MochiIonicon(
            name = iconName,
            contentDescription = label,
            tint = contentColor,
            size = 18.dp,
        )
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 溢出菜单壳:MochiSheet 列表项,后续追加项只扩展 actions 列表。 */
@Composable
private fun MoreMenuSheet(
    title: String,
    actions: List<RouteDetailMoreItem>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss, modifier = modifier) {
        MochiSheetHeader(title = title)
        MochiSheetContent {
            MochiListSection {
                actions.forEach { item ->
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

/** 底部操作栏两态:视图切换项收进「更多」菜单,菜单文案随横/纵视图变化。 */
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
