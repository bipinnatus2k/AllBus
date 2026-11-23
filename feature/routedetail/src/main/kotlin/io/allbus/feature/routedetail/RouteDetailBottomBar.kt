package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassCapsule
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.theme.MochiTheme

/**
 * 底部操作栏(smartbus-beijing BottomBar 还原,三键全真接线):
 * 上车提醒 → 提醒配置弹层;视图切换 → 横向线路图 ↔ 纵向站点时间轴;快捷方式 → 钉选小组件。
 * M3 Surface 条 → MochiGlassCapsule 玻璃胶囊(docs/liquid-glass-migration.md §四#12,
 * 原型 dock/操作行同款):backdrop 取 LocalMochiBackdrop.current,玻璃关时回退纯色胶囊;
 * 布局仍占内容流(不悬浮遮挡时间轴),三键点击/testTag 语义不变。
 */
@Composable
fun RouteDetailBottomBar(
    isVerticalView: Boolean,
    onToggleView: () -> Unit,
    onOpenAlert: () -> Unit,
    onPinWidget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MochiGlassCapsule(
        backdrop = LocalMochiBackdrop.current,
        material = MochiTheme.materials.bar,
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(56.dp)) {
            BottomBarItem(
                iconName = "notifications",
                label = stringResource(R.string.route_bar_alert),
                tag = "route/bar-alert",
                onClick = onOpenAlert,
                modifier = Modifier.weight(1f),
            )
            BottomBarItem(
                iconName = if (isVerticalView) "grid" else "list",
                label = stringResource(
                    if (isVerticalView) R.string.route_bar_view_horizontal else R.string.route_bar_view_vertical,
                ),
                tag = "route/bar-view",
                onClick = onToggleView,
                modifier = Modifier.weight(1f),
            )
            BottomBarItem(
                iconName = "add-circle",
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
    iconName: String,
    label: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 图标/文字读 Mochi 主题 ink 槽:玻璃语境下与玻璃面色同源,玻璃关时同样是品牌 ink 色。
    val contentColor = MochiTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(modifier = Modifier.height(24.dp), contentAlignment = Alignment.Center) {
            MochiIonicon(name = iconName, contentDescription = label, tint = contentColor)
        }
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote,
            color = contentColor,
            maxLines = 1,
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
