package io.allbus.core.plugin

import io.allbus.core.backend.PluginSource

/**
 * 插件包内容读取器。
 * - Android 实现(:app):ASSET → AssetManager("plugins/<ref>/<path>");FILE → SAF/私有目录;
 * - 测试实现:直接从 classpath("/plugin/<ref>/<path>",即 :plugins:* 资源)读取。
 */
fun interface PluginContentReader {
    fun readText(source: PluginSource, path: String): String
}
