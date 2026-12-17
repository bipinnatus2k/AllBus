package io.allbus.core.designsystem.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.ThemeColor
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.darkColorScheme as mochiDarkColorScheme
import ui.feice.mochi.theme.lightColorScheme as mochiLightColorScheme
import ui.feice.mochi.theme.mochiGlassMaterials

/** 一个品牌色家族的六档色调(10/20/30/40/80/90),与 Color.kt 的现有 Blue 系列风格一致。 */
private data class ToneFamily(
    val tone10: Color,
    val tone20: Color,
    val tone30: Color,
    val tone40: Color,
    val tone80: Color,
    val tone90: Color,
)

/**
 * 「主题色 + 深浅」解析出的完整品牌槽位(不含中性族与 error 族)。
 * 独立于 [MochiColorScheme],便于 JVM 单测直接断言各槽位取值。
 */
@Immutable
internal data class BrandColorSlots(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val inversePrimary: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
)

private val BlueTones = ToneFamily(Blue10, Blue20, Blue30, Blue40, Blue80, Blue90)
private val DarkBlueTones = ToneFamily(DarkBlue10, DarkBlue20, DarkBlue30, DarkBlue40, DarkBlue80, DarkBlue90)
private val YellowTones = ToneFamily(Yellow10, Yellow20, Yellow30, Yellow40, Yellow80, Yellow90)
private val GreenTones = ToneFamily(Green10, Green20, Green30, Green40, Green80, Green90)
private val DarkGreenTones = ToneFamily(DarkGreen10, DarkGreen20, DarkGreen30, DarkGreen40, DarkGreen80, DarkGreen90)
private val LimeTones = ToneFamily(Lime10, Lime20, Lime30, Lime40, Lime80, Lime90)
private val BrandOrangeTones = ToneFamily(
    BrandOrange10,
    BrandOrange20,
    BrandOrange30,
    BrandOrange40,
    BrandOrange80,
    BrandOrange90,
)
private val DarkOrangeTones = ToneFamily(DarkOrange10, DarkOrange20, DarkOrange30, DarkOrange40, DarkOrange80, DarkOrange90)
private val AmberTones = ToneFamily(Amber10, Amber20, Amber30, Amber40, Amber80, Amber90)
private val PurpleTones = ToneFamily(Purple10, Purple20, Purple30, Purple40, Purple80, Purple90)
private val DarkPurpleTones = ToneFamily(DarkPurple10, DarkPurple20, DarkPurple30, DarkPurple40, DarkPurple80, DarkPurple90)
private val TealTones = ToneFamily(Teal10, Teal20, Teal30, Teal40, Teal80, Teal90)
private val PinkTones = ToneFamily(Pink10, Pink20, Pink30, Pink40, Pink80, Pink90)
private val DarkPinkTones = ToneFamily(DarkPink10, DarkPink20, DarkPink30, DarkPink40, DarkPink80, DarkPink90)
private val CoralTones = ToneFamily(Coral10, Coral20, Coral30, Coral40, Coral80, Coral90)

/** 主题色 → 主色/辅色/第三色三组色调;蓝沿用现有 Blue/DarkBlue/Yellow 系列。 */
private fun toneFamilies(themeColor: ThemeColor): Triple<ToneFamily, ToneFamily, ToneFamily> = when (themeColor) {
    ThemeColor.BLUE -> Triple(BlueTones, DarkBlueTones, YellowTones)
    ThemeColor.GREEN -> Triple(GreenTones, DarkGreenTones, LimeTones)
    ThemeColor.ORANGE -> Triple(BrandOrangeTones, DarkOrangeTones, AmberTones)
    ThemeColor.PURPLE -> Triple(PurpleTones, DarkPurpleTones, TealTones)
    ThemeColor.PINK -> Triple(PinkTones, DarkPinkTones, CoralTones)
}

/**
 * 「主题色 + 深浅」→ 品牌槽位(纯函数,可单测):
 * - 浅色:primary/secondary/tertiary 取 tone40,on* 取白;容器取 tone90、容器前景取 tone10;
 *   inversePrimary 取 tone80;
 * - 深色:primary/secondary/tertiary 取 tone80,on* 取 tone20;容器取 tone30、容器前景取 tone90;
 *   inversePrimary 取 tone40。
 * 默认主题色 BLUE 的取值与改造前的固定 Blue 品牌槽位逐槽一致。
 */
internal fun brandColorSlots(themeColor: ThemeColor, isDark: Boolean): BrandColorSlots {
    val (primary, secondary, tertiary) = toneFamilies(themeColor)
    return if (isDark) {
        BrandColorSlots(
            primary = primary.tone80,
            onPrimary = primary.tone20,
            primaryContainer = primary.tone30,
            onPrimaryContainer = primary.tone90,
            inversePrimary = primary.tone40,
            secondary = secondary.tone80,
            onSecondary = secondary.tone20,
            secondaryContainer = secondary.tone30,
            onSecondaryContainer = secondary.tone90,
            tertiary = tertiary.tone80,
            onTertiary = tertiary.tone20,
            tertiaryContainer = tertiary.tone30,
            onTertiaryContainer = tertiary.tone90,
        )
    } else {
        BrandColorSlots(
            primary = primary.tone40,
            onPrimary = Color.White,
            primaryContainer = primary.tone90,
            onPrimaryContainer = primary.tone10,
            inversePrimary = primary.tone80,
            secondary = secondary.tone40,
            onSecondary = Color.White,
            secondaryContainer = secondary.tone90,
            onSecondaryContainer = secondary.tone10,
            tertiary = tertiary.tone40,
            onTertiary = Color.White,
            tertiaryContainer = tertiary.tone90,
            onTertiaryContainer = tertiary.tone10,
        )
    }
}

/**
 * Mochi 层配色(§2.2):种子色 + PaletteStyle.Vibrant 生成,再 copy 覆盖。
 * - 中性族(background/surface/分组卡底/ink/描边)恒覆盖为 AceBus 原型值(原型/AceBus.html:50-57/:85-90);
 * - 品牌族(primary/secondary/tertiary/error)仅在动态色关闭时逐槽对齐 AllBus 品牌方案:
 *   由 [brandColorSlots] 按 [themeColor] + 深浅给出五套品牌色之一;
 *   动态色开启时保持种子色生成结果(种子取系统 Monet 主色,见 [AllBusTheme])。
 */
internal fun mochiBrandColorScheme(
    isDark: Boolean,
    dynamic: Boolean,
    seed: Color,
    themeColor: ThemeColor,
): MochiColorScheme {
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
    val brand = brandColorSlots(themeColor = themeColor, isDark = isDark)
    return if (isDark) {
        neutral.copy(
            primary = brand.primary,
            onPrimary = brand.onPrimary,
            primaryContainer = brand.primaryContainer,
            onPrimaryContainer = brand.onPrimaryContainer,
            inversePrimary = brand.inversePrimary,
            secondary = brand.secondary,
            onSecondary = brand.onSecondary,
            secondaryContainer = brand.secondaryContainer,
            onSecondaryContainer = brand.onSecondaryContainer,
            tertiary = brand.tertiary,
            onTertiary = brand.onTertiary,
            tertiaryContainer = brand.tertiaryContainer,
            onTertiaryContainer = brand.onTertiaryContainer,
            error = Red80,
            onError = Red20,
            errorContainer = Red30,
            onErrorContainer = Red90,
        )
    } else {
        neutral.copy(
            primary = brand.primary,
            onPrimary = brand.onPrimary,
            primaryContainer = brand.primaryContainer,
            onPrimaryContainer = brand.onPrimaryContainer,
            inversePrimary = brand.inversePrimary,
            secondary = brand.secondary,
            onSecondary = brand.onSecondary,
            secondaryContainer = brand.secondaryContainer,
            onSecondaryContainer = brand.onSecondaryContainer,
            tertiary = brand.tertiary,
            onTertiary = brand.onTertiary,
            tertiaryContainer = brand.tertiaryContainer,
            onTertiaryContainer = brand.onTertiaryContainer,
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
 * @param isDarkTheme 深浅双态。调用方按「跟随昼夜变化」开关解析:开启时传系统深浅
 *   (isSystemInDarkTheme());关闭时不随系统深色主题切换——本轮没有手动深色开关,取浅色(false)。
 * @param isDynamicColor 动态色:Android 12+ 取系统 Monet 主色当种子(更老系统退回品牌色);
 *   开启时忽略 [themeColor],保持系统动态取色行为。
 * @param liquidGlass 液态玻璃开关(默认关,§2.6:玻璃耗电,由设置屏开关经 app 接线传入;
 *   开启时浮在内容上的栏/菜单/弹层用玻璃,页面无玻璃分支)
 * @param backgroundMode 背景模式:由根级 [AllBusLightField] 消费(AUTO 现有光场 / WEATHER 本轮按 AUTO /
 *   NEUTRAL 中性无彩色光斑 / OFF 纯页面底);主题层保留该参数以保持外观设置输入完整。
 * @param themeColor 主题色:动态色关闭时按此选五套品牌色之一;默认 [ThemeColor.BLUE] 与旧画面一致。
 * @param ambienceStrength 氛围强度(0..100,默认 50):由根级 [AllBusLightField] 消费,控制光斑整体 alpha。
 */
@Composable
// backgroundMode / ambienceStrength 是外观设置的统一入口参数:主题层只负责品牌色,
// 背景光场由根级 AllBusLightField 消费同一份参数(两者在 app 根接线处成对传入)。
@Suppress("UnusedParameter")
fun AllBusTheme(
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    isDynamicColor: Boolean = true,
    liquidGlass: Boolean = false,
    backgroundMode: BackgroundMode = BackgroundMode.AUTO,
    themeColor: ThemeColor = ThemeColor.BLUE,
    ambienceStrength: Int = 50,
    content: @Composable () -> Unit,
) {
    val dynamicColor = isDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val context = LocalContext.current
    // 动态色种子:Monet system_accent1_500(与旧 Material You 方案同一来源);
    // 关闭时取主题色主色当种子(默认蓝 = 旧固定种子 Blue40,保证旧调用方画面不变)。
    val seedColor = remember(context, dynamicColor, themeColor) {
        if (dynamicColor) {
            Color(context.getColor(android.R.color.system_accent1_500))
        } else {
            brandColorSlots(themeColor = themeColor, isDark = false).primary
        }
    }
    // HCT 生成在库内有参数缓存,种子/深浅/动态色/主题色任一变化才重建整套方案。
    val mochiColors = remember(seedColor, isDarkTheme, dynamicColor, themeColor) {
        mochiBrandColorScheme(
            isDark = isDarkTheme,
            dynamic = dynamicColor,
            seed = seedColor,
            themeColor = themeColor,
        )
    }
    // shapes 用库默认 defaultShapes():extraLarge 28=容器(原型 --r-panel)、largeIncreased 20=内部组
    // (原型 18 无对应槽位,统一落 20)、full=胶囊(999),与 §2.5 一致,不重定义 MochiShapes。
    val materials = remember(liquidGlass) {
        if (liquidGlass) mochiGlassMaterials() else MochiMaterials()
    }

    // backgroundMode / ambienceStrength 属于外观设置:主题层保留为统一的外观参数入口,
    // 背景绘制由根级 AllBusLightField 消费(见 AllBusLightField KDoc)。
    MochiTheme(
        colors = mochiColors,
        textStyles = AllBusTypography,
        systemBarAppearance = true,
        materials = materials,
        content = content,
    )
}
