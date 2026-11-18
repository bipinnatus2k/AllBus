package io.allbus.widget.glance.details

import android.content.Context
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.RegisteredPlugin
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.plugin.PluginContentReader
import io.allbus.core.plugin.PluginLoader
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.time.Clock
import kotlinx.coroutines.launch

/**
 * 小部件进程内的轻量图:内置插件 + TransitClient(独立于主进程 Koin,
 * WorkManager 可能运行在独立进程;实例缓存,进程内单份)。
 * 激活后端/插件启停读取与主进程同一份 SettingsStore。
 */
object WidgetGraph {

    @Volatile
    private var cached: TransitClient? = null

    fun transitClient(context: Context): TransitClient =
        cached ?: build(context.applicationContext).also { cached = it }

    /** 主进程设置变更后释放旧插件图;下次访问按新配置重建。 */
    fun invalidate() {
        val old = cached ?: return
        cached = null
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            old.reloadBackends()
        }
    }

    private fun build(context: Context): TransitClient {
        val clock = Clock.systemDefaultZone()
        val settings = SettingsStore(context)
        val reader = PluginContentReader { source, path ->
            when (source.kind) {
                io.allbus.core.backend.PluginSource.SourceKind.ASSET ->
                    context.assets.open("plugins/${source.ref}/$path")
                        .bufferedReader(Charsets.UTF_8).use { it.readText() }
                io.allbus.core.backend.PluginSource.SourceKind.FILE ->
                    File(context.filesDir, "plugins/${source.ref}/$path").readText(Charsets.UTF_8)
            }
        }
        val loader = PluginLoader(
            engine = io.allbus.core.plugin.QuickJsEngine(reader),
            contentReader = reader,
            httpClient = HttpClient(OkHttp) { followRedirects = false },
            configResolver = { manifest -> settings.backendConfig(manifest) },
        )
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock)
        val registry = BackendRegistry(
            nativeBackends = emptyList(),
            pluginProvider = {
                val installedRefs = File(context.filesDir, "plugins")
                    .listFiles()
                    ?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.map { it.name }
                    .orEmpty()
                listOf("demo" to "io.allbus.demo", "reference" to "io.allbus.reference")
                    .filter { (_, id) -> settings.isPluginEnabled(id) }
                    .mapNotNull { (ref, _) ->
                        loader.loadAsset(ref).getOrNull()?.let { install ->
                            RegisteredPlugin(install.backend, install::close)
                        }
                    } +
                    installedRefs
                        .filter { settings.isPluginEnabled(it) }
                        .mapNotNull { ref ->
                            loader.loadFile(ref).getOrNull()?.let { install ->
                                RegisteredPlugin(install.backend, install::close)
                            }
                        }
            },
        )
        return TransitClient(
            registry = registry,
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), poller, clock),
            detailCache = detailCache,
            poller = poller,
            selector = BackendSelector { states ->
                val activeId = settings.activeBackendId()
                states.filterIsInstance<BackendState.Active>()
                    .firstOrNull { it.manifest.id.raw == activeId }
                    ?.manifest?.id
            },
            clock = clock,
        )
    }
}
