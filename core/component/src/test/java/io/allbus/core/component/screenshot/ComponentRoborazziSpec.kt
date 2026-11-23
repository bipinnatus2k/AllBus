package io.allbus.core.component.screenshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.component.tabbar.AllBusDockBar
import io.allbus.core.component.text.QuarkTextField
import io.allbus.core.designsystem.theme.AllBusTheme
import kotlinx.collections.immutable.toImmutableList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiTabBarScrollBehavior
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.theme.MochiTheme

/**
 * 组件库金标准截图(Roborazzi,JVM Robolectric RNG 渲染,无需设备)。
 * 金标准由 recordRoborazziDebug 生成于 src/test/screenshots,verifyRoborazziDebug 比对;
 * Robolectric 仅作截图底座(作用域内解禁,docs/screenshot-testing.md),SDK 由
 * src/test/resources/robolectric.properties 钉住,保证金标准跨机稳定。
 *
 * 液态玻璃迁移(docs/liquid-glass-migration.md §7.1):JVM 无 AGSL,玻璃按材质 fallback 画纯色,
 * 金标准按 fallback 形态录制——玻璃关(默认)与玻璃开的 JVM 形态一致,verify 不算误报。
 * 旧「浮动标签栏」金标准名保留(文件名与历史金标准 1:1),内容已换成玻璃 dock AllBusDockBar。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComponentRoborazziSpec {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `浮动标签栏 - 浅色`() = captureFloatingTabBar(isDarkTheme = false)

    @Test
    fun `浮动标签栏 - 深色`() = captureFloatingTabBar(isDarkTheme = true)

    @Test
    fun `脚手架 - 浅色`() = captureAppScaffold(isDarkTheme = false)

    @Test
    fun `脚手架 - 深色`() = captureAppScaffold(isDarkTheme = true)

    @Test
    fun `搜索输入框 - 浅色`() = captureSearchTextField(isDarkTheme = false)

    @Test
    fun `搜索输入框 - 深色`() = captureSearchTextField(isDarkTheme = true)

    private fun capture(name: String, isDarkTheme: Boolean, content: @Composable () -> Unit) {
        composeRule.setContent {
            // JVM 渲染禁用 dynamic color(需 Android 12 动态取色,金标准必须确定)
            AllBusTheme(isDarkTheme = isDarkTheme, isDynamicColor = false) {
                Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) { content() }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    /** 玻璃 dock:与 AllBusNavHost 同构的 4 项(首页/公告/设置/搜索),MochiIonicon 描边/实心成对。 */
    private fun captureFloatingTabBar(isDarkTheme: Boolean) = capture(
        name = "floating_tab_bar_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        AllBusDockBar(
            selectedIndex = 0,
            onSelect = {},
            items = dockItems(),
            scrollBehavior = rememberMochiTabBarScrollBehavior(),
        )
    }

    private fun captureAppScaffold(isDarkTheme: Boolean) = capture(
        name = "app_scaffold_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        AppScaffold(title = "站点详情") {
            Text(
                text = "内容区",
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    private fun captureSearchTextField(isDarkTheme: Boolean) = capture(
        name = "search_text_field_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        QuarkTextField(
            value = "",
            onValueChange = {},
            modifier = Modifier.padding(16.dp),
            placeholderText = "搜索线路或站点",
        )
    }

    private fun dockItems() = listOf(
        MochiTabItem(
            label = "首页",
            icon = { tint -> MochiIonicon(name = "home", tint = tint) },
            selectedIcon = { tint -> MochiIonicon(name = "home", style = MochiIconStyle.Filled, tint = tint) },
        ),
        MochiTabItem(
            label = "公告",
            icon = { tint -> MochiIonicon(name = "notifications", tint = tint) },
            selectedIcon = { tint -> MochiIonicon(name = "notifications", style = MochiIconStyle.Filled, tint = tint) },
        ),
        MochiTabItem(
            label = "设置",
            icon = { tint -> MochiIonicon(name = "settings", tint = tint) },
            selectedIcon = { tint -> MochiIonicon(name = "settings", style = MochiIconStyle.Filled, tint = tint) },
        ),
        MochiTabItem(
            label = "搜索",
            icon = { tint -> MochiIonicon(name = "search", tint = tint) },
            selectedIcon = { tint -> MochiIonicon(name = "search", style = MochiIconStyle.Filled, tint = tint) },
        ),
    ).toImmutableList()

    private fun themeSuffix(isDarkTheme: Boolean) = if (isDarkTheme) "dark" else "light"
}
