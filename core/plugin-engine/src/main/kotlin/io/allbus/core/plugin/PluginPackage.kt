package io.allbus.core.plugin

import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.PluginManifestParser
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** 已校验的插件包(plugin.json + 入口 JS 等文本文件)。 */
data class PluginPackage(
    val manifest: BackendManifest,
    val files: Map<String, String>,
)

/**
 * SAF 安装用的插件包格式:zip,必须含 plugin.json 与 manifest.entry 指定的 JS。
 * 这里只做纯 JVM 解析与安全检查,落盘由 :app 的安装器完成。
 */
object PluginPackages {

    private const val MAX_TOTAL_CHARS = 1_000_000

    fun read(input: InputStream): TransitOutcome<PluginPackage> = runCatching {
        val files = LinkedHashMap<String, String>()
        var total = 0
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name.replace('\\', '/')
                if (name.startsWith("/") || name.split('/').any { it == ".." || it.isEmpty() }) {
                    throw IllegalArgumentException("非法插件包路径: ${entry.name}")
                }
                if (!name.endsWith(".js") && !name.endsWith(".json") && !name.endsWith(".txt")) {
                    throw IllegalArgumentException("插件包只允许 js/json/txt: ${entry.name}")
                }
                val text = readLimited(zip, MAX_TOTAL_CHARS - total).toString(Charsets.UTF_8)
                total += text.length
                files[name] = text
            }
        }
        val manifestJson = files["plugin.json"]
            ?: throw IllegalArgumentException("插件包缺少 plugin.json")
        val manifestObj = Json.parseToJsonElement(manifestJson) as? JsonObject
            ?: throw IllegalArgumentException("plugin.json 不是对象")
        val manifest = when (val parsed = PluginManifestParser().parse(manifestObj)) {
            is TransitOutcome.Ok -> parsed.value
            is TransitOutcome.Err -> throw IllegalArgumentException(parsed.error.message ?: "manifest 无效")
        }
        // 纯声明式原生包(NATIVE、entry=null)不含 JS;QUICKJS 包必须含入口文件
        manifest.entry?.let { entry ->
            if (!files.containsKey(entry)) {
                throw IllegalArgumentException("插件包缺少入口文件: $entry")
            }
        }
        PluginPackage(manifest, files)
    }.fold(
        onSuccess = { TransitOutcome.Ok(it) },
        onFailure = { TransitOutcome.Err(TransitError.Parse("插件包无效: ${it.message}")) },
    )

    private fun readLimited(zip: ZipInputStream, limit: Int): ByteArray {
        if (limit <= 0) throw IllegalArgumentException("插件包过大")
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = zip.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > limit) throw IllegalArgumentException("插件包过大")
        }
        return out.toByteArray()
    }
}
