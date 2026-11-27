package io.allbus.di

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import io.allbus.MainActivity
import io.allbus.core.alerting.AlertNavigation
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CITY_AUTO
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.CityDirectoryCache
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PluginEngine
import io.allbus.core.backend.PluginSource
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.TransitBackend
import io.allbus.core.data.AndroidLocationProvider
import io.allbus.core.data.AutoCityResolver
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.CityDirectory
import io.allbus.core.data.CityDirectoryRepository
import io.allbus.core.data.CitySelector
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.ManifestOnlyBackend
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.RegisteredPlugin
import io.allbus.core.data.SearchRepository
import io.allbus.core.data.TransitClient
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.database.AllBusDatabase
import io.allbus.core.datastore.DataStoreCityDirectoryCache
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.model.TransitOutcome
import io.allbus.core.plugin.PluginContentReader
import io.allbus.core.plugin.PluginLoader
import io.allbus.core.plugin.QuickJsEngine
import io.allbus.core.plugin.gtfs.GtfsBackendFactory
import io.allbus.core.plugin.gtfs.KtorFeedFetcher
import io.allbus.feature.settings.BackendSettingsGateway
import io.allbus.plugin.AndroidPluginReader
import io.allbus.plugin.PluginZipInstaller
import io.allbus.widget.glance.details.WidgetGraph
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** 默认激活:离线演示插件(reference 需 mockserver/LAN)。 */
const val DEFAULT_BACKEND_ID = "io.allbus.demo"

/** 资产目录名 → manifest id(启停键以 manifest id 为准)。 */
private val BUNDLED_PLUGINS = listOf(
    "demo" to DEFAULT_BACKEND_ID,
    "reference" to "io.allbus.reference",
    // 真实 GTFS/GTFS-RT 示例(docs/gtfs-native.md §5):纯声明式,激活后由宿主原生下载/解析
    "gtfs-elk" to "io.allbus.gtfs.elk",
    // 车来了(chelaile)全国公交实时:本地真机测试用(目录不入库,见 .git/info/exclude)
    "chelaile" to "io.allbus.chelaile",
)

val appModule = module {
    val clock = Clock.systemDefaultZone()

    single { AllBusDatabase.create(androidContext()) }
    single { get<AllBusDatabase>().searchHistoryDao() }
    single { get<AllBusDatabase>().browseHistoryDao() }
    single { get<AllBusDatabase>().favoriteDao() }
    single { get<AllBusDatabase>().alertRuleDao() }
    single { get<AllBusDatabase>().arrivalCacheDao() }
    single { SettingsStore(androidContext()) }

    // 提醒通知点击 → 站点详情深链(allbus://station?stopId=...&routeId=...&backendId=...&cityId=...)
    single<AlertNavigation> {
        AlertNavigation { context, rule ->
            val uri = Uri.Builder()
                .scheme("allbus")
                .authority("station")
                // MochiNavHost 深链解析:path 段即 stopId(allbus://station/{stopId})
                .appendPath(rule.stopId)
                .apply { rule.routeId?.let { appendQueryParameter("routeId", it) } }
                // 站点归属(docs/multi-backend.md §10.2):缺省 = 旧规则/旧通知,落到主站点
                .apply { rule.backendId?.let { appendQueryParameter("backendId", it) } }
                .apply { rule.cityId?.let { appendQueryParameter("cityId", it) } }
                .build()
            val intent = Intent(Intent.ACTION_VIEW, uri).setClass(context, MainActivity::class.java)
            PendingIntent.getActivity(
                context,
                rule.id.toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }

    single {
        HttpClient(OkHttp) {
            // 沙箱白名单只校验初始 URL:重定向交给插件显式处理,避免 3xx 绕过 net 白名单
            followRedirects = false
            engine { config { callTimeout(30_000, java.util.concurrent.TimeUnit.MILLISECONDS) } }
        }
    }
    single<PluginContentReader> { AndroidPluginReader(androidContext()) }
    // 必须按接口类型注册:Koin 按精确类型解析,PluginLoader 依赖 PluginEngine 而非 QuickJsEngine
    single<PluginEngine> { QuickJsEngine(get()) }
    // GTFS 原生协议族(docs/gtfs-native.md §8):声明即白名单;准备任务跑在独立 IO scope;
    // Context 读取延迟到 dirFor 调用时(JVM DI 图测试不触 Android Context)。
    // 先按具体类型注册(pluginProvider 需要 validate),再绑定接口类型供 PluginLoader 注入。
    single {
        GtfsBackendFactory(
            fetcher = KtorFeedFetcher(get()),
            dataDirs = { id -> File(androidContext().filesDir, "gtfs/${id.raw}") },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            clock = clock,
        )
    }
    single<io.allbus.core.backend.NativeBackendFactory> { get<GtfsBackendFactory>() }
    single {
        PluginLoader(
            engine = get(),
            contentReader = get(),
            httpClient = get(),
            configResolver = { manifest -> get<SettingsStore>().backendConfig(manifest) },
            nativeFactories = listOf(get<io.allbus.core.backend.NativeBackendFactory>()),
        )
    }

    single { PollEngine(clock, workDispatcher = Dispatchers.Default) }
    single { RouteDetailCache(clock) }
    single { CapabilityResolver(get()) }
    single { RealtimeOrchestrator(get(), get(), clock) }
    single<LocationProvider> { AndroidLocationProvider(androidContext()) }

    single {
        val settings = get<SettingsStore>()
        val loader = get<PluginLoader>()
        val appContext = androidContext()
        BackendRegistry(
            nativeBackends = emptyList<TransitBackend>(),
            pluginProvider = {
                val installedRefs = File(appContext.filesDir, "plugins")
                    .listFiles()
                    ?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.map { it.name }
                    .orEmpty()
                val sources = BUNDLED_PLUGINS.map { (ref, _) ->
                    PluginSource(PluginSource.SourceKind.ASSET, ref)
                } + installedRefs.map { ref ->
                    PluginSource(PluginSource.SourceKind.FILE, ref)
                }
                val seenIds = mutableSetOf<String>()
                val gtfsFactory = get<GtfsBackendFactory>()
                sources.mapNotNull { source ->
                    // 先读 manifest:不兼容插件也能以 Disabled 出现在设置页,且不执行 JS
                    val manifest = loader.peekManifest(source).getOrNull()
                        ?: return@mapNotNull null
                    if (!seenIds.add(manifest.id.raw)) return@mapNotNull null
                    if (!settings.isPluginEnabled(manifest.id.raw)) return@mapNotNull null
                    // 族+major 双匹配(docs/gtfs-native.md §6.2);原生族的空 capabilities 合法(宿主派生):
                    // 先看协商,再对可服务该族的工厂跑纯校验;具体失败原因进设置页 Disabled。
                    val negotiated = Negotiation.negotiate(manifest)
                    val nativeError = if (
                        manifest.engine == EngineKind.NATIVE &&
                        negotiated !is BackendState.Disabled &&
                        gtfsFactory.protocolFamily == manifest.protocol.substringBefore('/')
                    ) {
                        (gtfsFactory.validate(manifest) as? TransitOutcome.Err)?.error?.message
                    } else {
                        null
                    }
                    val disabledReason = when {
                        negotiated is BackendState.Disabled -> negotiated.reason
                        nativeError != null -> nativeError
                        else -> null
                    }
                    if (disabledReason != null) {
                        RegisteredPlugin(ManifestOnlyBackend(manifest, disabledReason))
                    } else {
                        val install = when (source.kind) {
                            PluginSource.SourceKind.ASSET -> loader.loadAsset(source.ref)
                            PluginSource.SourceKind.FILE -> loader.loadFile(source.ref)
                        }.getOrNull() ?: return@mapNotNull null
                        RegisteredPlugin(install.backend, install::close)
                    }
                }
            },
            // 聚合型后端的城市选择(docs/multi-backend.md §7.2):配置是唯一真相源,手动优先;
            // `@auto`/空白才问 AutoCityResolver。延迟到调用时 `get()` 打破
            // 注册表 ↔ 城市目录(AutoCityResolver 依赖目录仓库,目录仓库依赖注册表)的构造环。
            citySelector = CitySelector { backend ->
                val param = backend.manifest.cityParam ?: return@CitySelector null
                val stored = get<SettingsStore>().backendConfig(backend.manifest).value(param)
                val auto = if (stored.isNullOrBlank() || stored == CITY_AUTO) {
                    get<AutoCityResolver>().cityFor(backend.manifest.id)
                } else {
                    null
                }
                AutoCityResolver.selectCity(stored, auto)
            },
        )
    }
    single<BackendSelector> {
        val settings = get<SettingsStore>()
        BackendSelector { states ->
            (settings.activeBackendId()?.let { id -> BackendId(id) })
                ?: states.filterIsInstance<BackendState.Active>()
                    .firstOrNull { it.manifest.id.raw == DEFAULT_BACKEND_ID }?.manifest?.id
        }
    }
    // 城市目录(docs/multi-backend.md §6.1):快照落 DataStore,TTL 24h,失败保留上次快照
    single<CityDirectoryCache> { DataStoreCityDirectoryCache(get()) }
    single { CityDirectoryRepository(registry = get(), cache = get(), clock = clock) }
    single { AutoCityResolver(directories = get(), location = get(), clock = clock) }
    single {
        TransitClient(
            registry = get(),
            orchestrator = get(),
            detailCache = get(),
            poller = get(),
            selector = get(),
            clock = clock,
            workDispatcher = Dispatchers.Default,
        )
    }

    // 设置页只依赖接口;这里把 SettingsStore + Registry 组装成网关
    single<BackendSettingsGateway> {
        val settings = get<SettingsStore>()
        val transit = get<TransitClient>()
        val cityDirectories = get<CityDirectoryRepository>()
        val appContext = androidContext()
        val installer = PluginZipInstaller(appContext, reservedIds = BUNDLED_PLUGINS.map { it.second }.toSet())
        object : BackendSettingsGateway {
            override suspend fun activeBackendId(): String? = settings.activeBackendId()

            override suspend fun setActiveBackendId(id: String) = settings.setActiveBackendId(id)

            override suspend fun cityDirectory(backendId: String): CityDirectory =
                cityDirectories.directory(BackendId(backendId))

            override suspend fun autoCity(backendId: String): String? =
                get<AutoCityResolver>().cityFor(BackendId(backendId))

            override suspend fun isPluginEnabled(pluginId: String): Boolean =
                settings.isPluginEnabled(pluginId)

            override suspend fun setPluginEnabled(pluginId: String, enabled: Boolean) =
                settings.setPluginEnabled(pluginId, enabled)

            override suspend fun backendConfig(manifest: io.allbus.core.backend.BackendManifest) =
                settings.backendConfig(manifest)

            override suspend fun setBackendValue(
                backendId: String,
                key: String,
                value: String,
                secret: Boolean,
            ) {
                if (secret) {
                    settings.setBackendSecret(backendId, key, value)
                } else {
                    settings.setBackendValue(backendId, key, value)
                }
            }

            override suspend fun reloadBackends() {
                transit.reloadBackends()
                WidgetGraph.invalidate()
            }

            override suspend fun bundledPluginIds(): List<String> = withContext(Dispatchers.IO) {
                (
                    BUNDLED_PLUGINS.map { it.second } +
                        File(appContext.filesDir, "plugins")
                            .listFiles()
                            ?.filter { it.isDirectory && !it.name.startsWith(".") }
                            ?.map { it.name }
                            .orEmpty()
                    ).distinct()
            }

            override suspend fun installPlugin(uri: Uri): Result<String> {
                val result = installer.install(uri)
                if (result.isSuccess) reloadBackends()
                return result
            }
        }
    }

    single { SearchRepository(get()) }
    single { HistoryRepository(get(), get()) }
    single { FavoriteRepository(get()) }
    // 行池的温上游生命周期与应用同长(滚出 3s 停轮询、TTL 内滚回续流),独立 IO scope
    single { TransitRowRepository(get(), get(), scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) }
}
