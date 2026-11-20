package io.allbus.core.designsystem.semantic

import org.junit.Assert.assertEquals
import org.junit.Test

/** 竖排站名分块规则:CJK(含 CJK 标点)逐字、拉丁逐词、空格断行。 */
class VerticalChunksTest {

    @Test
    fun `中文站名逐字竖排`() {
        assertEquals(listOf("汽", "车", "站"), verticalChunks("汽车站"))
    }

    @Test
    fun `拉丁站名逐词竖排`() {
        assertEquals(listOf("Ełk", "Centrum"), verticalChunks("Ełk Centrum"))
    }

    @Test
    fun `连续拉丁串含数字与连写符号`() {
        assertEquals(listOf("DK21", "A2"), verticalChunks("DK21 A2"))
    }

    @Test
    fun `中英混合按规则分块`() {
        assertEquals(listOf("火", "车", "站", "East", "口"), verticalChunks("火车站 East口"))
    }

    @Test
    fun `CJK 标点逐字成块`() {
        assertEquals(listOf("站", "、", "东"), verticalChunks("站、东"))
    }

    @Test
    fun `空名回退为原串`() {
        assertEquals(listOf(""), verticalChunks(""))
    }
}
