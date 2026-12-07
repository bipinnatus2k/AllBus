package io.allbus.widget.glance.details

import android.content.Context
import io.allbus.core.data.AndroidLocationProvider
import io.allbus.core.data.TransitClient
import io.allbus.core.plugin.PluginContentReader
import io.allbus.core.runtime.BUNDLED_PLUGINS
import io.allbus.core.runtime.BackendRuntimeFactory
import io.allbus.core.runtime.BackendRuntimeInputs
import io.allbus.core.runtime.DEFAULT_BACKEND_ID
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 小部件进程内的轻量图:内置插件 + TransitClient(独立于主进程 Koin,
 * WorkManager 可能运行在独立进程;实例缓存,进程内单份)。
 * 装配逻辑全部在 :core:backend-runtime;这里只传数据——清单取与主图同一份来源。
 */
object WidgetGraph {

    /** 进程级 scope:invalidate 的重载任务共享 SupervisorJob,不随调用点泄漏。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 进程级 HttpClient:插件图重建时复用,避免每次 invalidate 泄漏 OkHttp 线程池。 */
    private val httpClient by lazy {
        io.ktor.client.HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
            followRedirects = false
        }
    }

    @Volatile
    private var cached: TransitClient? = null

    fun transitClient(context: Context): TransitClient =
        cached ?: build(context.applicationContext).also { cached = it }

    /** 主进程设置变更后释放旧插件图;下次访问按新配置重建。 */
    fun invalidate() {
        val old = cached ?: return
        cached = null
        scope.launch {
            old.reloadBackends()
        }
    }

    private fun build(context: Context): TransitClient {
        val reader = PluginContentReader { source, path ->
            when (source.kind) {
                io.allbus.core.backend.PluginSource.SourceKind.ASSET ->
                    context.assets.open("plugins/${source.ref}/$path")
                        .bufferedReader(Charsets.UTF_8).use { it.readText() }
                io.allbus.core.backend.PluginSource.SourceKind.FILE ->
                    File(context.filesDir, "plugins/${source.ref}/$path").readText(Charsets.UTF_8)
            }
        }
        return BackendRuntimeFactory().assemble(
            inputs = BackendRuntimeInputs(
                bundledPlugins = BUNDLED_PLUGINS,
                settings = io.allbus.core.datastore.SettingsStore(context),
                contentReader = reader,
                engine = io.allbus.core.plugin.QuickJsEngine(reader),
                httpClient = httpClient,
                gtfsDataDirs = { id -> File(context.filesDir, "gtfs/${id.raw}") },
                installedPluginsDir = { File(context.filesDir, "plugins") },
                location = AndroidLocationProvider(context),
                scope = scope,
                // 主站点回退与主图同源(工单 08:widget 图不再缺回退)
                defaultBackendId = DEFAULT_BACKEND_ID,
            ),
        ).transit
    }
}
