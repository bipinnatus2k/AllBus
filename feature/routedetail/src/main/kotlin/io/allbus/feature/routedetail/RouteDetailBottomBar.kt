package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiFloatingToolbar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.theme.MochiTheme

/**
 * 底部操作栏:直接使用组件库的 [MochiFloatingToolbar](iOS 26 浮动工具栏),
 * 不再自绘玻璃胶囊。三项均为 [MochiBarGroupItem],图标 + 小字一行,
 * testTag 语义保持不变;窗口 inset 由外层 AppScaffold 统一让出,这里传 0 避免双重避让。
 */
@Composable
fun RouteDetailBottomBar(
    isVerticalView: Boolean,
    onToggleView: () -> Unit,
    onOpenAlert: () -> Unit,
    onPinWidget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MochiFloatingToolbar(
        modifier = modifier
            .fillMaxWidth()
            .testTag("route/bottom-toolbar"),
        windowInsets = WindowInsets(0),
    ) {
        BottomBarItem(
            iconName = "notifications",
            label = stringResource(R.string.route_bar_alert),
            tag = "route/bar-alert",
            onClick = onOpenAlert,
        )
        BottomBarItem(
            iconName = if (isVerticalView) "grid" else "list",
            label = stringResource(
                if (isVerticalView) R.string.route_bar_view_horizontal else R.string.route_bar_view_vertical,
            ),
            tag = "route/bar-view",
            onClick = onToggleView,
        )
        BottomBarItem(
            iconName = "add-circle",
            label = stringResource(R.string.route_bar_pin),
            tag = "route/bar-pin",
            onClick = onPinWidget,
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
    val contentColor = MochiTheme.colorScheme.onSurfaceVariant
    MochiBarGroupItem(
        onClick = onClick,
        modifier = Modifier.testTag(tag),
        width = 90.dp,
    ) {
        Column(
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
}

/** 底部操作栏两态:视图切换钮图标随横向/纵向视图变化。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteDetailBottomBarPreview() {
    AllBusTheme(isDynamicColor = false) {
        Column {
            RouteDetailBottomBar(isVerticalView = false, onToggleView = {}, onOpenAlert = {}, onPinWidget = {})
            RouteDetailBottomBar(isVerticalView = true, onToggleView = {}, onOpenAlert = {}, onPinWidget = {})
        }
    }
}
