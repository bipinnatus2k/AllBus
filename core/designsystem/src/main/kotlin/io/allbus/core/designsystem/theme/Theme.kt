package io.allbus.core.designsystem.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.darkColorScheme as mochiDarkColorScheme
import ui.feice.mochi.theme.lightColorScheme as mochiLightColorScheme
import ui.feice.mochi.theme.mochiGlassMaterials

/**
 * Mochi 层配色(§2.2):种子色 + PaletteStyle.Vibrant 生成,再 copy 覆盖。
 * - 中性族(background/surface/分组卡底/ink/描边)恒覆盖为 AceBus 原型值(原型/AceBus.html:50-57/:85-90);
 * - 品牌族(primary/secondary/tertiary/error)仅在动态色关闭时逐槽对齐 AllBus 品牌方案,
 *   动态色开启时保持种子色生成结果(种子取系统 Monet 主色,见 [AllBusTheme])。
 */
private fun mochiBrandColorScheme(isDark: Boolean, dynamic: Boolean, seed: Color): MochiColorScheme {
    val generated = if (isDark) {
        mochiDarkColorScheme(keyColor = seed, style = PaletteStyle.Vibrant)
    } else {
        mochiLightColorScheme(keyColor = seed, style = PaletteStyle.Vibrant)
    }
    val neutral = if (isDark) {
        generated.copy(
            background = DarkPage,
            onBackground = DarkInk,
            surface = DarkPage,
            onSurface = DarkInk,
            onSurfaceVariant = DarkInkVariant,
            surfaceBright = DarkCard,
            surfaceDim = DarkBg1,
            surfaceContainerLowest = DarkPage,
            surfaceContainerLow = DarkGroupLow,
            surfaceContainer = DarkCard,
            surfaceContainerHigh = DarkGroupHigh,
            surfaceContainerHighest = DarkGroupHighest,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
        )
    } else {
        generated.copy(
            background = LightPage,
            onBackground = LightInk,
            surface = LightPage,
            onSurface = LightInk,
            onSurfaceVariant = LightInkVariant,
            surfaceBright = LightCard,
            surfaceDim = LightBg3,
            surfaceContainerLowest = LightCard,
            surfaceContainerLow = LightCardLow,
            surfaceContainer = LightPage,
            surfaceContainerHigh = LightBg3,
            surfaceContainerHighest = LightBg1,
            outline = LightOutline,
            outlineVariant = LightOutlineVariant,
        )
    }
    if (dynamic) return neutral
    return if (isDark) {
        neutral.copy(
            primary = Blue80,
            onPrimary = Blue20,
            primaryContainer = Blue30,
            onPrimaryContainer = Blue90,
            inversePrimary = Blue40,
            secondary = DarkBlue80,
            onSecondary = DarkBlue20,
            secondaryContainer = DarkBlue30,
            onSecondaryContainer = DarkBlue90,
            tertiary = Yellow80,
            onTertiary = Yellow20,
            tertiaryContainer = Yellow30,
            onTertiaryContainer = Yellow90,
            error = Red80,
            onError = Red20,
            errorContainer = Red30,
            onErrorContainer = Red90,
        )
    } else {
        neutral.copy(
            primary = Blue40,
            onPrimary = Color.White,
            primaryContainer = Blue90,
            onPrimaryContainer = Blue10,
            inversePrimary = Blue80,
            secondary = DarkBlue40,
            onSecondary = Color.White,
            secondaryContainer = DarkBlue90,
            onSecondaryContainer = DarkBlue10,
            tertiary = Yellow40,
            onTertiary = Color.White,
            tertiaryContainer = Yellow90,
            onTertiaryContainer = Yellow10,
            error = Red40,
            onError = Color.White,
            errorContainer = Red90,
            onErrorContainer = Red10,
        )
    }
}

/**
 * AllBus 主题(docs/liquid-glass-migration.md §2.1):
 * MochiTheme 单层接管配色/字阶/材质/系统栏;M3 依赖已移除,不再保留 MaterialTheme 叠层,
 * 所有文案与控件统一读 MochiTheme 槽位。
 *
 * @param isDarkTheme 深浅双态
 * @param isDynamicColor 动态色:Android 12+ 取系统 Monet 主色当种子(更老系统退回品牌蓝)
 * @param liquidGlass 液态玻璃开关(默认关,§2.6:玻璃耗电,由设置屏开关经 app 接线传入;
 *   开启时浮在内容上的栏/菜单/弹层用玻璃,页面无玻璃分支)
 */
@Composable
fun AllBusTheme(
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    isDynamicColor: Boolean = true,
    liquidGlass: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dynamicColor = isDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val context = LocalContext.current
    // 动态色种子:Monet system_accent1_500(与旧 Material You 方案同一来源);关闭时用品牌蓝。
    val seedColor = remember(context, dynamicColor) {
        if (dynamicColor) Color(context.getColor(android.R.color.system_accent1_500)) else Blue40
    }
    // HCT 生成在库内有参数缓存,种子/深浅/动态色任一变化才重建整套方案。
    val mochiColors = remember(seedColor, isDarkTheme, dynamicColor) {
        mochiBrandColorScheme(isDark = isDarkTheme, dynamic = dynamicColor, seed = seedColor)
    }
    // shapes 用库默认 defaultShapes():extraLarge 28=容器(原型 --r-panel)、largeIncreased 20=内部组
    // (原型 18 无对应槽位,统一落 20)、full=胶囊(999),与 §2.5 一致,不重定义 MochiShapes。
    val materials = remember(liquidGlass) {
        if (liquidGlass) mochiGlassMaterials() else MochiMaterials()
    }

    MochiTheme(
        colors = mochiColors,
        textStyles = AllBusTypography,
        systemBarAppearance = true,
        materials = materials,
        content = content,
    )
}
