package io.allbus.core.plugin

import io.allbus.core.backend.Negotiation
import io.allbus.core.model.TransitError
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginPackageSpec {

    private fun manifest(entry: String = "main.js"): String = """
        {"id":"io.allbus.installed","name":"Installed","version":"1.0.0",
         "protocol":"${Negotiation.HOST_PROTOCOL}","capabilities":["notices"],
         "net":[],"settings":[],"entry":"$entry","minHostApi":1}
    """.trimIndent()

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `合法zip_解析manifest与文件`() {
        val pkg = PluginPackages.read(
            zip("plugin.json" to manifest(), "main.js" to "allbus.plugin({});").inputStream(),
        ).getOrNull()!!

        assertEquals("io.allbus.installed", pkg.manifest.id.raw)
        assertEquals("allbus.plugin({});", pkg.files["main.js"])
    }

    @Test
    fun `缺plugin_json_Parse`() {
        val err = PluginPackages.read(zip("main.js" to "").inputStream()).errorOrNull()
        assertTrue(err is TransitError.Parse)
    }

    @Test
    fun `路径穿越_Parse`() {
        val err = PluginPackages.read(
            zip("plugin.json" to manifest(), "../evil.js" to "x", "main.js" to "").inputStream(),
        ).errorOrNull()
        assertTrue(err is TransitError.Parse)
        assertTrue(err!!.message!!.contains("非法"))
    }

    @Test
    fun `缺入口文件_Parse`() {
        val err = PluginPackages.read(
            zip("plugin.json" to manifest(entry = "missing.js")).inputStream(),
        ).errorOrNull()
        assertTrue(err is TransitError.Parse)
        assertTrue(err!!.message!!.contains("missing.js"))
    }

    // ── 原生声明式包(gtfs-native.md §6.2):NATIVE、entry=null 的 zip 只含 plugin.json ──

    private fun gtfsManifest(entry: String? = null): String =
        if (entry == null) {
            """{"id":"io.allbus.gtfs.mini","name":"Mini","version":"1.0.0",
               "protocol":"allbus.gtfs/1","static":{"url":"https://example.org/gtfs.zip"}}"""
        } else {
            """{"id":"io.allbus.gtfs.mini","name":"Mini","version":"1.0.0",
               "protocol":"allbus.gtfs/1","static":{"url":"https://example.org/gtfs.zip"},
               "entry":"$entry"}"""
        }

    @Test
    fun `gtfs 纯声明包_仅plugin_json_放行`() {
        val pkg = PluginPackages.read(zip("plugin.json" to gtfsManifest()).inputStream()).getOrNull()!!
        assertEquals("io.allbus.gtfs.mini", pkg.manifest.id.raw)
        assertEquals(null, pkg.manifest.entry)
    }

    @Test
    fun `gtfs 包声明entry_缺文件_Parse_有文件_放行`() {
        val missing = PluginPackages.read(zip("plugin.json" to gtfsManifest("auth.js")).inputStream()).errorOrNull()
        assertTrue(missing is TransitError.Parse)

        val ok = PluginPackages.read(
            zip("plugin.json" to gtfsManifest("auth.js"), "auth.js" to "allbus.gtfsAuth({});").inputStream(),
        ).getOrNull()!!
        assertEquals("auth.js", ok.manifest.entry)
    }
}
