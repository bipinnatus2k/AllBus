package io.allbus.core.gtfs.csv

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * RFC4180 子集 CSV 解析(docs/gtfs-native.md §7):字节级快路径,
 * 引号/逗号/CRLF/BOM/字段内换行/转义引号;空行跳过;首行 header 原样交由调用方处理。
 */
class CsvReaderSpec {

    private fun parse(text: String): List<List<String>> {
        val out = mutableListOf<List<String>>()
        CsvReader().rows(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8))) { out.add(it) }
        return out
    }

    @Test
    fun `基本解析_首行为header`() {
        val rows = parse("stop_id,stop_name\nS1,车站一\nS2,车站二\n")
        assertEquals(listOf("stop_id", "stop_name"), rows[0])
        assertEquals(listOf("S1", "车站一"), rows[1])
        assertEquals(listOf("S2", "车站二"), rows[2])
        assertEquals(3, rows.size)
    }

    @Test
    fun `引号字段含逗号`() {
        assertEquals(listOf("a", "b,c", "d"), parse("""a,"b,c",d""").single())
    }

    @Test
    fun `引号字段内换行`() {
        assertEquals(listOf("a", "line1\nline2"), parse("a,\"line1\nline2\"").single())
    }

    @Test
    fun `转义引号`() {
        // x,"say ""hi""" → 字段 = say "hi"
        assertEquals(listOf("x", "say \"hi\""), parse("x,\"say \"\"hi\"\"\"").single())
    }

    @Test
    fun `CRLF行尾`() {
        assertEquals(
            listOf(listOf("a", "b"), listOf("c", "d")),
            parse("a,b\r\nc,d\r\n"),
        )
    }

    @Test
    fun `BOM剥离`() {
        assertEquals(listOf(listOf("a", "b")), parse("\uFEFFa,b"))
    }

    @Test
    fun `空行跳过`() {
        assertEquals(
            listOf(listOf("a", "b"), listOf("c", "d")),
            parse("a,b\n\nc,d\n"),
        )
    }

    @Test
    fun `末行无换行符`() {
        assertEquals(listOf(listOf("a", "b")), parse("a,b"))
    }

    @Test
    fun `空字段`() {
        assertEquals(listOf("a", "", "c"), parse("a,,c").single())
    }

    @Test
    fun `跨缓冲区边界的多字节UTF8字段`() {
        val big = "线".repeat(100_000) // 300KB UTF-8,远超内部读缓冲
        val rows = parse("id,name\n1,$big\n")
        assertEquals(big, rows[1][1])
    }

    @Test
    fun `未闭合引号_宽容处理为普通字段`() {
        assertEquals(listOf("a", "b\"c"), parse("a,\"b\"c").single())
    }
}
