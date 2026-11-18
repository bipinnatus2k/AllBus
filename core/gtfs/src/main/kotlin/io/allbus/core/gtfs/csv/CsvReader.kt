package io.allbus.core.gtfs.csv

import java.io.InputStream

/**
 * RFC4180 子集 CSV 解析器(docs/gtfs-native.md §7/§17 L2):字节级状态机,
 * 引号/逗号/CRLF/BOM/字段内换行/转义引号;字段只在结束时做 UTF-8 解码,不逐行建 String。
 * 空行跳过;未闭合引号宽容处理(引号后半段并入字段);首行 header 原样交由调用方处理。
 */
class CsvReader {

    @Suppress("CyclomaticComplexMethod", "LongMethod") // RFC4180 状态机:分支即状态转移
    fun rows(input: InputStream, consume: (row: List<String>) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        val field = GrowableBytes()
        val row = ArrayList<String>(16)
        // 0=字段起始(可开引号) 1=普通字段 2=引号内 3=引号内刚见引号(转义或闭合)
        var state = 0
        var rowHasContent = false
        var pendingSkipLf = false
        var bomPending = true

        fun endField() {
            row.add(field.decodeUtf8AndReset())
        }

        fun endRow() {
            endField()
            if (rowHasContent || row.any { it.isNotEmpty() }) {
                consume(row.toList()) // 快照副本:row 复用,消费者持有不可变视图
            }
            row.clear()
            rowHasContent = false
        }

        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            var i = 0
            while (i < n) {
                val b = buffer[i]
                if (bomPending) {
                    // 跳过 UTF-8 BOM(EF BB BF);流不足 3 字节时按下不表(小文件罕见)
                    val hasBom = b == 0xEF.toByte() && i + 2 < n &&
                        buffer[i + 1] == 0xBB.toByte() && buffer[i + 2] == 0xBF.toByte()
                    if (hasBom) {
                        i += 3
                        bomPending = false
                        continue
                    }
                    bomPending = false
                }
                if (pendingSkipLf) {
                    pendingSkipLf = false
                    if (b == '\n'.code.toByte()) {
                        i++
                        continue
                    }
                }
                when (state) {
                    0 -> when (b) {
                        '"'.code.toByte() -> {
                            state = 2
                            rowHasContent = true
                        }
                        ','.code.toByte() -> endField()
                        '\n'.code.toByte() -> endRow()
                        '\r'.code.toByte() -> {
                            endRow()
                            pendingSkipLf = true
                        }
                        else -> {
                            field.append(b)
                            state = 1
                            rowHasContent = true
                        }
                    }
                    1 -> when (b) {
                        ','.code.toByte() -> {
                            endField()
                            state = 0
                        }
                        '\n'.code.toByte() -> {
                            endRow()
                            state = 0
                        }
                        '\r'.code.toByte() -> {
                            endRow()
                            state = 0
                            pendingSkipLf = true
                        }
                        else -> field.append(b)
                    }
                    2 -> when (b) {
                        '"'.code.toByte() -> state = 3
                        else -> field.append(b)
                    }
                    else -> when (b) { // 3:引号内刚见引号(推迟落笔:由下一字节决定转义/闭合/并入)
                        '"'.code.toByte() -> {
                            field.append('"'.code.toByte()) // "" = 字面引号
                            state = 2
                        }
                        ','.code.toByte() -> {
                            endField()
                            state = 0
                        }
                        '\n'.code.toByte() -> {
                            endRow()
                            state = 0
                        }
                        '\r'.code.toByte() -> {
                            endRow()
                            state = 0
                            pendingSkipLf = true
                        }
                        else -> {
                            // 宽容:散落引号并入字段(坏行,由上层计数)
                            field.append('"'.code.toByte())
                            field.append(b)
                            state = 1
                        }
                    }
                }
                i++
            }
        }
        if (state != 0 || rowHasContent || row.isNotEmpty()) {
            endRow() // 末行无换行符
        }
    }
}

/** 可增长字节数组:字段积累用,避免逐行 String 分配(docs/gtfs-native.md §17 L1/L2)。 */
internal class GrowableBytes(initial: Int = 64) {
    private var bytes = ByteArray(initial)
    private var size = 0

    fun append(b: Byte) {
        if (size == bytes.size) bytes = bytes.copyOf(bytes.size * 2)
        bytes[size++] = b
    }

    fun decodeUtf8AndReset(): String {
        val s = String(bytes, 0, size, Charsets.UTF_8)
        size = 0
        return s
    }
}
