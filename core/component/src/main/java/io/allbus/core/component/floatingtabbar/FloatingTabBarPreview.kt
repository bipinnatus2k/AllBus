package io.allbus.core.component.floatingtabbar

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme

/**
 * 浮动标签栏两态预览:展开(expanded)与收起(inline),收起态点击分组标签即展开。
 * 组件实现内联自上游(FloatingTabBar.kt 保持原样),预览独立成文件;
 * 该包在静态分析任务层整体豁免(见 QualityConventionPlugin),ktlint 格式仍生效。
 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FloatingTabBarPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                FloatingTabBar(isInline = false, selectedTabKey = "home") {
                    previewTabs()
                }
                FloatingTabBar(isInline = true, selectedTabKey = "home") {
                    previewTabs()
                }
            }
        }
    }
}

private fun FloatingTabBarScope.previewTabs() {
    tab(
        key = "home",
        title = { Text("首页") },
        icon = { Icon(Icons.Filled.Home, contentDescription = null) },
        onClick = {},
    )
    tab(
        key = "notice",
        title = { Text("公告") },
        icon = { Icon(Icons.Filled.Notifications, contentDescription = null) },
        onClick = {},
    )
    standaloneTab(
        key = "settings",
        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
        onClick = {},
    )
}
