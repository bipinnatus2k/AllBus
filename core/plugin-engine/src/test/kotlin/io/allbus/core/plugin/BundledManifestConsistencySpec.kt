package io.allbus.core.plugin

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 内联 manifest 与包内 plugin.json 一致性(工单 10):宿主只读包里的 plugin.json,
 * JS 里 `allbus.plugin({manifest:…})` 的内联副本此前没有任何检查——两边漂移时
 * 插件行为与设置页展示不一致,排查成本高。
 *
 * JS 内联对象是不带引号键的字面量,不做 JSON 解析;按标识字段(id/version/protocol/
 * entry/minHostApi)以字符串正则比对。
 */
class BundledManifestConsistencySpec {

    /** gtfs-elk 是纯声明式包(无 JS,无内联 manifest),不在一致性检查范围。 */
    private val plugins = listOf("demo", "reference")

    private fun pluginJson(ref: String): File {
        val candidates = listOf(
            File("../../plugins/$ref/src/main/resources/plugin/$ref/plugin.json"),
            File("../../../plugins/$ref/src/main/resources/plugin/$ref/plugin.json"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("plugin.json 不存在: $ref (cwd=${File(".").absolutePath})")
    }

    private fun mainJs(ref: String): String {
        val f = pluginJson(ref).parentFile.resolve("main.js")
        require(f.exists()) { "main.js 不存在: $ref" }
        return f.readText()
    }

    /** JS 文本中 `manifest: {` 起的整块(大括号配平,忽略字符串内的括号)。 */
    private fun manifestBlock(js: String): String {
        val anchor = Regex("manifest\\s*:").find(js) ?: error("main.js 无内联 manifest")
        val body = js.substring(anchor.range.last + 1)
        val openIdx = body.indexOf('{')
        var depth = 0
        var end = -1
        var inString = false
        var escape = false
        for (i in openIdx until body.length) {
            val c = body[i]
            when {
                escape -> escape = false
                c == '\\' && inString -> escape = true
                c == '"' || c == '\'' -> inString = !inString
                !inString && c == '{' -> depth++
                !inString && c == '}' -> {
                    depth--
                    if (depth == 0) {
                        end = i
                        break
                    }
                }
            }
        }
        require(end >= 0) { "内联 manifest 括号不配平" }
        return body.substring(openIdx, end + 1)
    }

    /** 从 manifest 块提取 `field: "value"`(字符串)或 `field: 数字`。 */
    private fun inlineField(block: String, field: String): String? {
        Regex("$field\\s*:\\s*[\"']([^\"']+)[\"']").find(block)?.let { return it.groupValues[1] }
        return Regex("$field\\s*:\\s*(\\d+)").find(block)?.groupValues?.get(1)
    }

    @Test
    fun `内联 manifest 与 plugin_json 的标识字段一致`() {
        for (ref in plugins) {
            val pack: JsonObject = Json.parseToJsonElement(pluginJson(ref).readText()).jsonObject
            val block = manifestBlock(mainJs(ref))
            for (field in listOf("id", "version", "protocol", "entry", "minHostApi")) {
                val packed = pack[field]?.takeIf { it is kotlinx.serialization.json.JsonPrimitive }
                    ?.toString()?.trim('"')
                assertEquals("plugin=$ref field=$field", packed, inlineField(block, field))
            }
        }
    }
}
