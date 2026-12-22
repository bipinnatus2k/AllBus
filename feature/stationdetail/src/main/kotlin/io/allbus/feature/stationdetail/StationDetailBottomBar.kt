package io.allbus.feature.stationdetail

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.mochiNavOccluder
import ui.feice.mochi.theme.MochiTheme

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
 * 站点详情底部操作栏(D5 键位,设计 166:260):右侧胶囊「换向 / 提醒 / 更多」,纯图标无文字标签。
 * 「更多」打开溢出菜单([MochiSheet] 列表项),收纳钉选小组件与地图入口;
 * 换向/提醒在无可用数据时禁用。放在 [MochiToolbarScaffold] 的 toolbar 槽内使用,自带导航栏避让。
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
    val directionLabel = stringResource(R.string.station_bar_direction)
    val alertLabel = stringResource(R.string.station_bar_alert)
    val pinLabel = stringResource(R.string.station_pin_widget)
    val moreActions = listOf(
        StationDetailMoreItem(label = pinLabel, iconName = "location", onClick = onPinWidget),
    ) + state.extraMoreItems
    val moreEnabled = state.pinEnabled || state.extraMoreItems.isNotEmpty()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .mochiNavOccluder()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("station/bottom-toolbar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
    ) {
        MochiBarGroup {
            StationBarItem(
                iconName = "swap-horizontal",
                label = directionLabel,
                tag = "station/bar-direction",
                enabled = state.directionEnabled,
                onClick = onSwitchDirection,
            )
            StationBarItem(
                iconName = "notifications",
                label = alertLabel,
                tag = "station/bar-alert",
                enabled = state.alertEnabled,
                onClick = onOpenAlert,
            )
            StationBarItem(
                iconName = "ellipsis-horizontal",
                label = moreLabel,
                tag = "station/bar-more",
                enabled = moreEnabled,
                onClick = { moreExpanded = true },
            )
        }
    }
    if (moreExpanded) {
        StationMoreMenuSheet(
            title = moreLabel,
            actions = moreActions,
            onDismiss = { moreExpanded = false },
        )
    }
}

@Composable
private fun RowScope.StationBarItem(
    iconName: String,
    label: String,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    MochiBarGroupItem(
        onClick = onClick,
        modifier = Modifier
            .testTag(tag)
            .semantics { contentDescription = label },
        enabled = enabled,
    ) {
        MochiIonicon(
            name = iconName,
            contentDescription = null,
            tint = MochiTheme.colorScheme.onSurface,
            size = 20.dp,
        )
    }
}

/** 溢出菜单壳:MochiSheet 列表项,后续追加项只扩展 actions 列表。 */
@Composable
private fun StationMoreMenuSheet(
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

/** 站点详情底栏两态(浅色/深色):右侧胶囊换向 / 提醒 / 更多。 */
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
