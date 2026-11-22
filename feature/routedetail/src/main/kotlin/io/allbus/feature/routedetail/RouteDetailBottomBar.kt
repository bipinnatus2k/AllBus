package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme

/**
 * 底部操作栏(smartbus-beijing BottomBar 还原,三键全真接线):
 * 上车提醒 → 提醒配置弹层;视图切换 → 横向线路图 ↔ 纵向站点时间轴;快捷方式 → 钉选小组件。
 */
@Composable
fun RouteDetailBottomBar(
    isVerticalView: Boolean,
    onToggleView: () -> Unit,
    onOpenAlert: () -> Unit,
    onPinWidget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(tonalElevation = 3.dp, modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.height(64.dp)) {
            BottomBarItem(
                icon = Icons.Filled.Notifications,
                label = stringResource(R.string.route_bar_alert),
                tag = "route/bar-alert",
                onClick = onOpenAlert,
                modifier = Modifier.weight(1f),
            )
            BottomBarItem(
                icon = if (isVerticalView) Icons.Filled.ViewWeek else Icons.Filled.TableRows,
                label = stringResource(
                    if (isVerticalView) R.string.route_bar_view_horizontal else R.string.route_bar_view_vertical,
                ),
                tag = "route/bar-view",
                onClick = onToggleView,
                modifier = Modifier.weight(1f),
            )
            BottomBarItem(
                icon = Icons.Filled.AddToHomeScreen,
                label = stringResource(R.string.route_bar_pin),
                tag = "route/bar-pin",
                onClick = onPinWidget,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BottomBarItem(
    icon: ImageVector,
    label: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
