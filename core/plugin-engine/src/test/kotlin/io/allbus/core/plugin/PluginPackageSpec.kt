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
}