package io.allbus.widget.glance.details

import android.content.Context
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CITY_AUTO
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.AndroidLocationProvider
import io.allbus.core.data.AutoCityResolver
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.CityDirectoryRepository
import io.allbus.core.data.CitySelector
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.RegisteredPlugin
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.DataStoreCityDirectoryCache
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.plugin.PluginContentReader
import io.allbus.core.plugin.PluginLoader
import io.allbus.core.plugin.gtfs.GtfsBackendFactory
import io.allbus.core.plugin.gtfs.KtorFeedFetcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 小部件进程内的轻量图:内置插件 + TransitClient(独立于主进程 Koin,
 * WorkManager 可能运行在独立进程;实例缓存,进程内单份)。
 * 激活后端/插件启停读取与主进程同一份 SettingsStore。
 */
object WidgetGraph {

    /** 进程级 scope:invalidate 的重载任务共享 SupervisorJob,不随调用点泄漏。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 进程级 HttpClient:插件图重建时复用,避免每次 invalidate 泄漏 OkHttp 线程池。 */
    private val httpClient by lazy { HttpClient(OkHttp) { followRedirects = false } }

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
            httpClient = httpClient,
            configResolver = { manifest -> settings.backendConfig(manifest) },
            // 修复既有缺口:此前未装配 GTFS 原生工厂,GTFS 后端的钉选站取数恒失败
            nativeFactories = listOf(
                GtfsBackendFactory(
                    fetcher = KtorFeedFetcher(httpClient),
                    dataDirs = { id -> File(context.filesDir, "gtfs/${id.raw}") },
                    scope = scope,
                    clock = clock,
                ),
            ),
        )
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock, workDispatcher = Dispatchers.Default)
        // 聚合型后端的城市选择(docs/multi-backend.md §7.2)。注册表 ↔ 目录仓库互相需要
        // (目录要后端实例、注册表要城市选择),用可变持有者打破构造环;构建期不会被调用。
        val autoCity = AtomicReference<AutoCityResolver?>(null)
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
            citySelector = CitySelector { backend ->
                val param = backend.manifest.cityParam ?: return@CitySelector null
                val stored = settings.backendConfig(backend.manifest).value(param)
                val auto = if (stored.isNullOrBlank() || stored == CITY_AUTO) {
                    autoCity.get()?.cityFor(backend.manifest.id)
                } else {
                    null
                }
                AutoCityResolver.selectCity(stored, auto)
            },
        )
        // 目录仓库需要注册表(取后端实例),故在注册表建好后再装自动选城
        autoCity.set(
            AutoCityResolver(
                directories = CityDirectoryRepository(
                    registry = registry,
                    cache = DataStoreCityDirectoryCache(settings),
                    clock = clock,
                ),
                location = AndroidLocationProvider(context),
                clock = clock,
            ),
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
            workDispatcher = Dispatchers.Default,
        )
    }
}
