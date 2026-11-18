package io.allbus.plugin

import android.content.Context
import io.allbus.core.backend.PluginSource
import io.allbus.core.plugin.PluginContentReader
import java.io.File

/**
 * 插件包读取:
 * - ASSET: assets/plugins/<ref>/<path>(经 SyncPluginAssetsTask 拷入);
 * - FILE:  files/plugins/<ref>/<path>(SAF 安装后由 PluginZipInstaller 落盘)。
 */
class AndroidPluginReader(private val context: Context) : PluginContentReader {
    override fun readText(source: PluginSource, path: String): String =
        when (source.kind) {
            PluginSource.SourceKind.ASSET ->
                context.assets.open("plugins/${source.ref}/$path")
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
            PluginSource.SourceKind.FILE ->
                File(context.filesDir, "plugins/${source.ref}/$path").readText(Charsets.UTF_8)
        }
}
