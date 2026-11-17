package io.allbus.di

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.PluginEngine
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.TransitBackend
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.SearchRepository
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AllBusDatabase
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.plugin.PluginContentReader
import io.allbus.core.plugin.PluginLoader
import io.allbus.core.plugin.QuickJsEngine
import io.allbus.plugin.AndroidAssetReader
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.time.Clock
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** 默认激活:离线演示插件(reference 需 mockserver/LAN)。 */
const val DEFAULT_BACKEND_ID = "io.allbus.demo"

val appModule = module {
    val clock = Clock.systemDefaultZone()

    single { AllBusDatabase.create(androidContext()) }
    single { get<AllBusDatabase>().searchHistoryDao() }
    single { get<AllBusDatabase>().favoriteDao() }
    single { get<AllBusDatabase>().alertRuleDao() }
    single { get<AllBusDatabase>().arrivalCacheDao() }
    single { SettingsStore(androidContext()) }

    single {
        HttpClient(OkHttp) {
            engine { config { callTimeout(30_000, java.util.concurrent.TimeUnit.MILLISECONDS) } }
        }
    }
    single<PluginContentReader> { AndroidAssetReader(androidContext()) }
    // 必须按接口类型注册:Koin 按精确类型解析,PluginLoader 依赖 PluginEngine 而非 QuickJsEngine
    single<PluginEngine> { QuickJsEngine(get()) }
    single {
        PluginLoader(
            engine = get(),
            contentReader = get(),
            httpClient = get(),
            configResolver = { manifest -> get<SettingsStore>().backendConfig(manifest) },
        )
    }

    single { PollEngine(clock) }
    single { RouteDetailCache(clock) }
    single { CapabilityResolver(get()) }
    single { RealtimeOrchestrator(get(), get(), clock) }

    single {
        val settings = get<SettingsStore>()
        val loader = get<PluginLoader>()
        BackendRegistry(
            nativeBackends = emptyList<TransitBackend>(),
            pluginProvider = {
                listOf("demo", "reference")
                    .filter { settings.isPluginEnabled(it) }
                    .mapNotNull { ref -> loader.loadAsset(ref).getOrNull()?.backend }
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
    single {
        TransitClient(
            registry = get(),
            orchestrator = get(),
            detailCache = get(),
            poller = get(),
            selector = get(),
            clock = clock,
        )
    }

    single { SearchRepository(get()) }
    single { HistoryRepository(get()) }
    single { FavoriteRepository(get()) }
}
