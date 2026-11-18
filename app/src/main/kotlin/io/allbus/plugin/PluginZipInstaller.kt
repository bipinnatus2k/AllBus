package io.allbus.plugin

import android.content.Context
import android.net.Uri
import io.allbus.core.plugin.PluginPackages
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SAF 安装 .zip 插件包:解析校验 → 写 files/plugins/<id>/ → 返回 manifest id。
 * 先写临时目录再整体替换,避免安装失败破坏已安装版本。
 */
class PluginZipInstaller(
    private val context: Context,
    /** 内置插件 id:安装包不得覆盖,避免设置页出现重复后端。 */
    private val reservedIds: Set<String> = emptySet(),
) {

    suspend fun install(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val packageData = context.contentResolver.openInputStream(uri)?.use { input ->
                val outcome = PluginPackages.read(input)
                outcome.getOrNull() ?: error("插件包无效: ${outcome.errorOrNull()?.message}")
            } ?: error("无法读取所选文件")
            val id = packageData.manifest.id.raw
            require(id.matches(Regex("[A-Za-z0-9_][A-Za-z0-9._-]*"))) { "插件 id 含非法字符: $id" }
            require(id !in reservedIds) { "插件 id 与内置插件冲突: $id" }

            val root = File(context.filesDir, "plugins").apply { mkdirs() }
            val finalDir = File(root, id)
            // 防御性校验:id 本身已限制字符集,这里再保证目标不逃逸 plugins/
            require(
                finalDir.canonicalPath.startsWith(root.canonicalPath + File.separator),
            ) { "插件目录越界: $id" }

            val temp = File(root, ".tmp-${System.nanoTime()}")
            val backup = File(root, ".old-${System.nanoTime()}")
            var oldMoved = false
            temp.mkdirs()
            try {
                packageData.files.forEach { (path, content) ->
                    val target = File(temp, path)
                    target.parentFile?.mkdirs()
                    target.writeText(content, Charsets.UTF_8)
                }
                if (finalDir.exists()) {
                    check(finalDir.renameTo(backup)) { "无法替换已安装版本" }
                    oldMoved = true
                }
                if (!temp.renameTo(finalDir)) {
                    // 新版本落盘失败:恢复旧版本,避免破坏已安装插件
                    if (oldMoved) backup.renameTo(finalDir)
                    error("插件落盘失败")
                }
                backup.deleteRecursively()
                id
            } finally {
                temp.deleteRecursively()
            }
        }
    }
}
