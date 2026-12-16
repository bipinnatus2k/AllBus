package io.allbus.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import io.allbus.core.model.ThemeColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** v3 外观主题(工单 03)纯函数单测:主题色 → 品牌槽位、氛围强度 → 光斑 alpha。 */
class AppearanceThemeTest {

    private data class Tones(
        val tone10: Color,
        val tone20: Color,
        val tone30: Color,
        val tone40: Color,
        val tone80: Color,
        val tone90: Color,
    )

    private fun assertPalette(themeColor: ThemeColor, primary: Tones, secondary: Tones, tertiary: Tones) {
        val light = brandColorSlots(themeColor, isDark = false)
        assertEquals(primary.tone40, light.primary)
        assertEquals(Color.White, light.onPrimary)
        assertEquals(primary.tone90, light.primaryContainer)
        assertEquals(primary.tone10, light.onPrimaryContainer)
        assertEquals(primary.tone80, light.inversePrimary)
        assertEquals(secondary.tone40, light.secondary)
        assertEquals(Color.White, light.onSecondary)
        assertEquals(secondary.tone90, light.secondaryContainer)
        assertEquals(secondary.tone10, light.onSecondaryContainer)
        assertEquals(tertiary.tone40, light.tertiary)
        assertEquals(Color.White, light.onTertiary)
        assertEquals(tertiary.tone90, light.tertiaryContainer)
        assertEquals(tertiary.tone10, light.onTertiaryContainer)

        val dark = brandColorSlots(themeColor, isDark = true)
        assertEquals(primary.tone80, dark.primary)
        assertEquals(primary.tone20, dark.onPrimary)
        assertEquals(primary.tone30, dark.primaryContainer)
        assertEquals(primary.tone90, dark.onPrimaryContainer)
        assertEquals(primary.tone40, dark.inversePrimary)
        assertEquals(secondary.tone80, dark.secondary)
        assertEquals(secondary.tone20, dark.onSecondary)
        assertEquals(secondary.tone30, dark.secondaryContainer)
        assertEquals(secondary.tone90, dark.onSecondaryContainer)
        assertEquals(tertiary.tone80, dark.tertiary)
        assertEquals(tertiary.tone20, dark.onTertiary)
        assertEquals(tertiary.tone30, dark.tertiaryContainer)
        assertEquals(tertiary.tone90, dark.onTertiaryContainer)
    }

    @Test
    fun `默认蓝色保持旧品牌槽位取值`() {
        assertPalette(
            themeColor = ThemeColor.BLUE,
            primary = Tones(Blue10, Blue20, Blue30, Blue40, Blue80, Blue90),
            secondary = Tones(DarkBlue10, DarkBlue20, DarkBlue30, DarkBlue40, DarkBlue80, DarkBlue90),
            tertiary = Tones(Yellow10, Yellow20, Yellow30, Yellow40, Yellow80, Yellow90),
        )
    }

    @Test
    fun `绿橙紫粉四套主题色各有完整深浅槽位`() {
        assertPalette(
            themeColor = ThemeColor.GREEN,
            primary = Tones(Green10, Green20, Green30, Green40, Green80, Green90),
            secondary = Tones(DarkGreen10, DarkGreen20, DarkGreen30, DarkGreen40, DarkGreen80, DarkGreen90),
            tertiary = Tones(Lime10, Lime20, Lime30, Lime40, Lime80, Lime90),
        )
        assertPalette(
            themeColor = ThemeColor.ORANGE,
            primary = Tones(
                BrandOrange10,
                BrandOrange20,
                BrandOrange30,
                BrandOrange40,
                BrandOrange80,
                BrandOrange90,
            ),
            secondary = Tones(DarkOrange10, DarkOrange20, DarkOrange30, DarkOrange40, DarkOrange80, DarkOrange90),
            tertiary = Tones(Amber10, Amber20, Amber30, Amber40, Amber80, Amber90),
        )
        assertPalette(
            themeColor = ThemeColor.PURPLE,
            primary = Tones(Purple10, Purple20, Purple30, Purple40, Purple80, Purple90),
            secondary = Tones(DarkPurple10, DarkPurple20, DarkPurple30, DarkPurple40, DarkPurple80, DarkPurple90),
            tertiary = Tones(Teal10, Teal20, Teal30, Teal40, Teal80, Teal90),
        )
        assertPalette(
            themeColor = ThemeColor.PINK,
            primary = Tones(Pink10, Pink20, Pink30, Pink40, Pink80, Pink90),
            secondary = Tones(DarkPink10, DarkPink20, DarkPink30, DarkPink40, DarkPink80, DarkPink90),
            tertiary = Tones(Coral10, Coral20, Coral30, Coral40, Coral80, Coral90),
        )
    }

    @Test
    fun `五套主题色主色互不相同`() {
        val lightPrimaries = ThemeColor.entries.map { brandColorSlots(it, isDark = false).primary }
        val darkPrimaries = ThemeColor.entries.map { brandColorSlots(it, isDark = true).primary }
        assertEquals(ThemeColor.entries.size, lightPrimaries.toSet().size)
        assertEquals(ThemeColor.entries.size, darkPrimaries.toSet().size)
    }

    @Test
    fun `动态色关闭时按主题色覆盖品牌槽位且中性底色保持 AceBus 值`() {
        val green = mochiBrandColorScheme(
            isDark = false,
            dynamic = false,
            seed = Green40,
            themeColor = ThemeColor.GREEN,
        )
        assertEquals(Green40, green.primary)
        assertEquals(DarkGreen40, green.secondary)
        assertEquals(Lime40, green.tertiary)
        assertEquals(LightPage, green.background)
        assertEquals(LightInk, green.onBackground)

        val pinkDark = mochiBrandColorScheme(
            isDark = true,
            dynamic = false,
            seed = Pink40,
            themeColor = ThemeColor.PINK,
        )
        assertEquals(Pink80, pinkDark.primary)
        assertEquals(DarkPink80, pinkDark.secondary)
        assertEquals(Coral80, pinkDark.tertiary)
        assertEquals(DarkPage, pinkDark.background)
        assertEquals(DarkInk, pinkDark.onBackground)
    }

    @Test
    fun `动态色开启时忽略主题色并沿用系统种子生成`() {
        val blue = mochiBrandColorScheme(
            isDark = false,
            dynamic = true,
            seed = Green40,
            themeColor = ThemeColor.BLUE,
        )
        val pink = mochiBrandColorScheme(
            isDark = false,
            dynamic = true,
            seed = Green40,
            themeColor = ThemeColor.PINK,
        )
        assertEquals(blue, pink)
        assertNotEquals(Green40, blue.primary)
        assertEquals(LightPage, blue.background)
    }

    @Test
    fun `氛围强度映射到0到1的alpha并截断越界值`() {
        assertEquals(0f, ambienceAlpha(0), 0f)
        assertEquals(0.25f, ambienceAlpha(25), 0f)
        assertEquals(0.5f, ambienceAlpha(50), 0f)
        assertEquals(1f, ambienceAlpha(100), 0f)
        assertEquals(0f, ambienceAlpha(-10), 0f)
        assertEquals(1f, ambienceAlpha(150), 0f)
    }
}
