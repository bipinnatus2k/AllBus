package io.allbus.di

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import io.allbus.MainActivity
import io.allbus.core.alerting.AlertNavigation
import io.allbus.core.alerting.AlertRuleRepository
import io.allbus.core.alerting.AlertScheduleCoordinator
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.PluginEngine
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.AndroidLocationProvider
import io.allbus.core.data.AutoCityResolver
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.CityDirectory
import io.allbus.core.data.CityDirectoryRepository
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.SearchRepository
import io.allbus.core.data.TransitClient
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.database.AllBusDatabase
import io.allbus.core.datastore.DataStoreCityDirectoryCache
import io.allbus.core.plugin.PluginContentReader
import io.allbus.feature.settings.BackendSettingsGateway
import io.allbus.plugin.AndroidPluginReader
import io.allbus.plugin.PluginZipInstaller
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

val appModule = module {
    val clock = Clock.systemDefaultZone()
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    single { AllBusDatabase.create(androidContext()) }
    single { get<AllBusDatabase>().searchHistoryDao() }
    single { get<AllBusDatabase>().browseHistoryDao() }
    single { get<AllBusDatabase>().favoriteDao() }
    single { get<AllBusDatabase>().alertRuleDao() }
    single { io.allbus.core.datastore.SettingsStore(androidContext()) }

    // 提醒规则的领域归属(工单 12);调度对账从 App 启动即生效
    single { AlertRuleRepository(get()) }
    single { AlertScheduleCoordinator(androidContext(), get()).also { it.start(appScope) } }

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
                .apply { rule.site?.backendId?.let { appendQueryParameter("backendId", it.raw) } }
                .apply { rule.site?.cityId?.let { appendQueryParameter("cityId", it) } }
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

    // 提醒规则的领域归属(工单 12);调度对账从 App 启动即生效
    single { AlertRuleRepository(get()) }
    single {
        AlertScheduleCoordinator(androidContext(), get()).also { it.start(appScope) }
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
    single<PluginEngine> { io.allbus.core.plugin.QuickJsEngine(get()) }

    single { PollEngine(clock, workDispatcher = Dispatchers.Default) }
    single { RouteDetailCache(clock) }
    single { CapabilityResolver(get()) }
    single { RealtimeOrchestrator(get(), get(), clock) }
    single<LocationProvider> { AndroidLocationProvider(androidContext()) }

    single<CityDirectoryRepository> {
        CityDirectoryRepository(
            registry = get(),
            cache = DataStoreCityDirectoryCache(get()),
            clock = clock,
        )
    }
    single { AutoCityResolver(directories = get(), location = get(), clock = clock) }

    single<TransitClient> { get<io.allbus.core.runtime.BackendRuntime>().transit }
    single<BackendRegistry> {
        get<io.allbus.core.runtime.BackendRuntime>().registry
    }
    single {
        io.allbus.core.runtime.BackendRuntimeFactory().assemble(
            inputs = io.allbus.core.runtime.BackendRuntimeInputs(
                bundledPlugins = io.allbus.core.runtime.BUNDLED_PLUGINS,
                settings = get(),
                contentReader = get(),
                engine = get(),
                httpClient = get(),
                gtfsDataDirs = { id -> File(androidContext().filesDir, "gtfs/${id.raw}") },
                installedPluginsDir = { File(androidContext().filesDir, "plugins") },
                location = get(),
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                clock = clock,
                defaultBackendId = DEFAULT_BACKEND_ID,
            ),
        )
    }

    // 设置页只依赖接口;这里把 SettingsStore + Registry 组装成网关
    single<BackendSettingsGateway> {
        val settings = get<io.allbus.core.datastore.SettingsStore>()
        val transit = get<TransitClient>()
        val cityDirectories = get<CityDirectoryRepository>()
        val appContext = androidContext()
        val installer = PluginZipInstaller(
            appContext,
            reservedIds = io.allbus.core.runtime.BUNDLED_PLUGINS.map { it.id }.toSet(),
        )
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
                io.allbus.widget.glance.details.WidgetGraph.invalidate()
            }

            override suspend fun bundledPluginIds(): List<String> = withContext(Dispatchers.IO) {
                (
                    io.allbus.core.runtime.BUNDLED_PLUGINS.map { it.id } +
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
