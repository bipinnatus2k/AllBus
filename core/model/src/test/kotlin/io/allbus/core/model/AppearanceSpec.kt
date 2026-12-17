package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** 外观枚举的持久化取值:`raw` 稳定、未知值回退默认(存储损坏不让设置页崩溃)。 */
class AppearanceSpec {

    @Test
    fun `背景模式 raw 与回退`() {
        assertEquals("auto", BackgroundMode.AUTO.raw)
        assertEquals("weather", BackgroundMode.WEATHER.raw)
        assertEquals("neutral", BackgroundMode.NEUTRAL.raw)
        assertEquals("off", BackgroundMode.OFF.raw)
        assertEquals(BackgroundMode.AUTO, BackgroundMode.fromRaw(null))
        assertEquals(BackgroundMode.AUTO, BackgroundMode.fromRaw("unknown"))
        assertEquals(BackgroundMode.OFF, BackgroundMode.fromRaw("off"))
    }

    @Test
    fun `主题色 raw 与回退`() {
        assertEquals("blue", ThemeColor.BLUE.raw)
        assertEquals("green", ThemeColor.GREEN.raw)
        assertEquals("orange", ThemeColor.ORANGE.raw)
        assertEquals("purple", ThemeColor.PURPLE.raw)
        assertEquals("pink", ThemeColor.PINK.raw)
        assertEquals(ThemeColor.BLUE, ThemeColor.fromRaw(null))
        assertEquals(ThemeColor.BLUE, ThemeColor.fromRaw("unknown"))
        assertEquals(ThemeColor.PINK, ThemeColor.fromRaw("pink"))
    }
}
