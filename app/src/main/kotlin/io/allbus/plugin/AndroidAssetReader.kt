package io.allbus.plugin

import android.content.Context
import io.allbus.core.backend.PluginSource

/** ASSET 插件包读取:assets/plugins/<ref>/<path>(经 SyncPluginAssetsTask 拷入)。 */
class AndroidAssetReader(private val context: Context) : io.allbus.core.plugin.PluginContentReader {
    override fun readText(source: PluginSource, path: String): String =
        context.assets.open("plugins/${source.ref}/$path").bufferedReader(Charsets.UTF_8).use { it.readText() }
}
