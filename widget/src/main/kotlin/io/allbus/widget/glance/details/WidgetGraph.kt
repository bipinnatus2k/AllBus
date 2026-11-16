package io.allbus.widget.glance.details

import android.content.Context
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.PluginSource
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.plugin.PluginContentReader
import io.allbus.core.plugin.PluginLoader
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.time.Clock

/**
 * 小部件进程内的轻量图:离线 demo 插件 + TransitClient(独立于主进程 Koin,
 * WorkManager 可能运行在独立进程;实例缓存,进程内单份)。
 */
object WidgetGraph {

    @Volatile
    private var cached: TransitClient? = null

    fun transitClient(context: Context): TransitClient =
        cached ?: build(context.applicationContext).also { cached = it }

    private fun build(context: Context): TransitClient {
        val clock = Clock.systemDefaultZone()
        val reader = PluginContentReader { source, path ->
            context.assets.open("plugins/${source.ref}/$path").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        val loader = PluginLoader(
            engine = io.allbus.core.plugin.QuickJsEngine(reader),
            contentReader = reader,
            httpClient = HttpClient(OkHttp),
        )
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock)
        val registry = BackendRegistry(
            nativeBackends = emptyList(),
            pluginProvider = { listOfNotNull(loader.loadAsset("demo").getOrNull()?.backend) },
        )
        return TransitClient(
            registry = registry,
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), poller, clock),
            detailCache = detailCache,
            poller = poller,
            clock = clock,
        )
    }
}
