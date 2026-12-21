package io.allbus.feature.stationdetail

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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

private val StationBarItemWidth = 84.dp

/** 站点详情「更多」溢出菜单项(钉选小组件 / 地图等)。 */
data class StationDetailMoreItem(
    val label: String,
    val iconName: String,
    val onClick: () -> Unit,
)

/** 底栏可用态与额外菜单项(与回调分开，避免屏级函数参数膨胀)。 */
@Immutable
data class StationActionBarState(
    val directionEnabled: Boolean = true,
    val alertEnabled: Boolean = true,
    val pinEnabled: Boolean = true,
    val extraMoreItems: List<StationDetailMoreItem> = emptyList(),
)

/**
 * 站点详情底部操作栏(D5 键位):换向 / 提醒 / 更多。
 * 「更多」打开真实溢出菜单([MochiSheet] 列表项),收纳钉选小组件与地图入口;
 * 换向/提醒在无可用数据时禁用。放在 [MochiToolbarScaffold] 的 toolbar 槽内使用。
 */
@Composable
fun StationDetailBottomBar(
    onSwitchDirection: () -> Unit,
    onOpenAlert: () -> Unit,
    onPinWidget: () -> Unit,
    modifier: Modifier = Modifier,
    state: StationActionBarState = StationActionBarState(),
) {
    var moreExpanded by rememberSaveable { mutableStateOf(false) }
    val moreLabel = stringResource(R.string.station_bar_more)
    val pinLabel = stringResource(R.string.station_pin_widget)
    val moreActions = listOf(
        StationDetailMoreItem(label = pinLabel, iconName = "location", onClick = onPinWidget),
    ) + state.extraMoreItems

    MochiFloatingToolbar(
        modifier = modifier.fillMaxWidth().testTag("station/bottom-toolbar"),
    ) {
        BottomBarItem(
            iconName = "swap-horizontal",
            label = stringResource(R.string.station_bar_direction),
            tag = "station/bar-direction",
            enabled = state.directionEnabled,
            onClick = onSwitchDirection,
        )
        BottomBarItem(
            iconName = "notifications",
            label = stringResource(R.string.station_bar_alert),
            tag = "station/bar-alert",
            enabled = state.alertEnabled,
            onClick = onOpenAlert,
        )
        BottomBarItem(
            iconName = "ellipsis-horizontal",
            label = moreLabel,
            tag = "station/bar-more",
            enabled = state.pinEnabled || state.extraMoreItems.isNotEmpty(),
            onClick = { moreExpanded = true },
        )
    }
    if (moreExpanded) {
        MoreMenuSheet(
            title = moreLabel,
            actions = moreActions,
            onDismiss = { moreExpanded = false },
        )
    }
}

@Composable
private fun RowScope.BottomBarItem(
    iconName: String,
    label: String,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    MochiBarGroupItem(
        onClick = onClick,
        modifier = Modifier.testTag(tag),
        enabled = enabled,
        width = StationBarItemWidth,
    ) {
        BottomBarContent(
            iconName = iconName,
            label = label,
            modifier = Modifier.width(StationBarItemWidth),
        )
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
    actions: List<StationDetailMoreItem>,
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

/** 站点详情底栏两态(浅色/深色):换向 / 提醒 / 更多。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StationDetailBottomBarPreview() {
    AllBusTheme(isDynamicColor = false) {
        StationDetailBottomBar(
            onSwitchDirection = {},
            onOpenAlert = {},
            onPinWidget = {},
        )
    }
}
