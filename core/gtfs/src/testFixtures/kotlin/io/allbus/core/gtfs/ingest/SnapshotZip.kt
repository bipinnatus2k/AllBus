package io.allbus.core.gtfs.ingest

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** mini GTFS 测试包构造(:fixtures/gtfs/mini 为唯一事实源;zip 由测试程序打包,无二进制 fixture)。 */
object SnapshotZip {

    val FILES = listOf(
        "agency.txt", "feed_info.txt", "routes.txt", "stops.txt", "trips.txt",
        "stop_times.txt", "calendar.txt", "calendar_dates.txt", "shapes.txt",
    )

    fun mini(
        overrides: Map<String, String> = emptyMap(),
        omit: Set<String> = emptySet(),
        rootPrefix: String = "",
        extra: Map<String, String> = emptyMap(),
    ): ZipFile {
        val tmp = java.io.File.createTempFile("mini-gtfs", ".zip").apply {
            deleteOnExit()
            writeBytes(miniBytes(overrides, omit, rootPrefix, extra))
        }
        return ZipFile(tmp)
    }

    /**
     * zip 原始字节(壳测试:FakeFetcher 直接回放)。
     * [extra] 追加 FILES 之外的文件(pathways.txt/levels.txt 等可缺省文件)。
     */
    fun miniBytes(
        overrides: Map<String, String> = emptyMap(),
        omit: Set<String> = emptySet(),
        rootPrefix: String = "",
        extra: Map<String, String> = emptyMap(),
    ): ByteArray = ByteArrayOutputStream().let { out ->
        ZipOutputStream(out).use { z ->
// overrides/extra 的额外 key 允许测试按需追加可选表(如 fares/pathways),仍以 fixtures 为基线
            (FILES + extra.keys + overrides.keys).distinct().filter { it !in omit }.forEach { name ->
                val content = overrides[name] ?: extra[name] ?: readResource(name)
                z.putNextEntry(ZipEntry(rootPrefix + name))
                z.write(content.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        out.toByteArray()
    }

    fun readResource(name: String): String =
        Thread.currentThread().contextClassLoader.getResourceAsStream("gtfs/mini/$name")!!
            .bufferedReader(Charsets.UTF_8).readText()
}
