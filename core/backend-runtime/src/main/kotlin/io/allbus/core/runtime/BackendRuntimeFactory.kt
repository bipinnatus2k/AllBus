package io.allbus.core.runtime

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CITY_AUTO
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PluginSource
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.TransitBackend
import io.allbus.core.data.AutoCityResolver
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.CityDirectoryRepository
import io.allbus.core.data.CitySelector
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.ManifestOnlyBackend
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.RegisteredPlugin
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.DataStoreCityDirectoryCache
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.model.TransitOutcome
import io.allbus.core.plugin.PluginContentReader
import io.allbus.core.plugin.PluginLoader
import io.allbus.core.plugin.gtfs.GtfsBackendFactory
import io.allbus.core.plugin.gtfs.KtorFeedFetcher
import io.ktor.client.HttpClient
import java.io.File
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** 内置插件清单的一项:资产目录名(ref)→ manifest id(启停键以 manifest id 为准)。 */
data class BundledPlugin(val assetRef: String, val id: String)

/**
 * 后端运行时装配的输入:两个组合根(app 主图 / widget 小组件图)只传数据,不传接线。
 * 同一进程里两份实例靠同一份 [settings] 保持启停/配置一致。
 */
data class BackendRuntimeInputs(
    /** 内置插件清单(唯一来源由组合根传入;widget 图与主图传同一份)。 */
    val bundledPlugins: List<BundledPlugin>,
    /** 装载与配置读取的设置源;两图必须同源,否则启停状态漂移。 */
    val settings: SettingsStore,
    /** 插件包内容读取(assets/已安装包)。 */
    val contentReader: PluginContentReader,
    /** 插件引擎接缝(docs/architecture.md §5):生产 = QuickJsEngine,测试注入假实现。 */
    val engine: io.allbus.core.backend.PluginEngine,
    /** HTTP 客户端(进程内单份,由调用方持有生命周期)。 */
    val httpClient: HttpClient,
    /** GTFS 数据目录(按后端 id)。 */
    val gtfsDataDirs: (BackendId) -> File,
    /** 用户经 SAF 安装的插件包落盘目录(延迟求值:JVM 图测试无 Android Context)。 */
    val installedPluginsDir: () -> File,
    /** 定位(自动选城)。 */
    val location: LocationProvider,
    /** 后端准备/摄入任务的宿主 scope。 */
    val scope: CoroutineScope,
    val clock: Clock = Clock.systemDefaultZone(),
    /** 无用户激活记录时的默认后端(主站点回退,BackendId.raw);null = 无回退(widget 图旧行为)。
     * 保持 String:与 SettingsStore.activeBackendId() 同形,比较发生在 states 的 raw 上。 */
    val defaultBackendId: String? = null,
)

/** 装配产物:注册表 + 门面 + 协作件。组合根只消费 [TransitClient];设置页取 [cityDirectories]/[autoCity]。 */
class BackendRuntime(
    val registry: BackendRegistry,
    val transit: TransitClient,
    /** 城市目录仓库(与 transit 同一套缓存;设置页展示目录用)。 */
    val cityDirectories: CityDirectoryRepository,
    /** 自动选城器(与 citySelector 同源,设置页展示「自动」结果用)。 */
    val autoCity: AutoCityResolver,
)

/**
 * 后端运行时的唯一归属:发现插件 → peek manifest → 协商/声明校验 → 装载 →
 * 注册表 → 城市目录 → 自动选城 → TransitClient。此前这 47 行逻辑在 AppModule 与
 * WidgetGraph 各有一份且已漂移(清单不一致、主站点回退缺失、不兼容插件悄悄消失)。
 */
class BackendRuntimeFactory {

    fun assemble(inputs: BackendRuntimeInputs): BackendRuntime {
        val clock = inputs.clock
        val settings = inputs.settings
        val loader = PluginLoader(
            engine = inputs.engine,
            contentReader = inputs.contentReader,
            httpClient = inputs.httpClient,
            configResolver = { manifest -> settings.backendConfig(manifest) },
            nativeFactories = listOf(gtfsFactory(inputs)),
        )
        // 聚合型后端的城市选择(docs/multi-backend.md §7.2):配置是唯一真相源,手动优先;
        // `@auto`/空白才问 AutoCityResolver。目录仓库需要注册表、注册表的选择器需要选城器,
        // 用可变持有者打破构造环;选择器只在首次访问后端时被调用,持有者必然已就位。
        val autoCity = AtomicReference<AutoCityResolver?>(null)
        val registry = BackendRegistry(
            nativeBackends = emptyList(),
            pluginProvider = { loadPlugins(inputs, loader) },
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
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock, workDispatcher = Dispatchers.Default)
        val cityDirectories = CityDirectoryRepository(
            registry = registry,
            cache = DataStoreCityDirectoryCache(settings),
            clock = clock,
        )
        val resolver = AutoCityResolver(
            directories = cityDirectories,
            location = inputs.location,
            clock = clock,
        )
        autoCity.set(resolver)
        val transit = TransitClient(
            registry = registry,
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), poller, clock),
            detailCache = detailCache,
            poller = poller,
            selector = BackendSelector { states ->
                settings.activeBackendId()?.let { id -> BackendId(id) }
                    ?: inputs.defaultBackendId?.let { default ->
                        states.filterIsInstance<BackendState.Active>()
                            .firstOrNull { it.manifest.id.raw == default }?.manifest?.id
                    }
            },
            clock = clock,
            workDispatcher = Dispatchers.Default,
        )
        return BackendRuntime(registry, transit, cityDirectories, resolver)
    }

    /**
     * 发现与装载(原 AppModule.pluginProvider 的 47 行):内置资产 + 用户已安装包。
     * 不兼容插件以「已停用」占位出现在设置页,不悄悄消失(widget 图旧行为已修正)。
     */
    private suspend fun loadPlugins(
        inputs: BackendRuntimeInputs,
        loader: PluginLoader,
    ): List<RegisteredPlugin> {
        val settings = inputs.settings
        val installedRefs = inputs.installedPluginsDir().listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.map { it.name }
            .orEmpty()
        val sources = inputs.bundledPlugins.map { bundled ->
            PluginSource(PluginSource.SourceKind.ASSET, bundled.assetRef)
        } + installedRefs.map { ref ->
            PluginSource(PluginSource.SourceKind.FILE, ref)
        }
        val seenIds = mutableSetOf<String>()
        val gtfsFactory = gtfsFactory(inputs)
        return sources.mapNotNull { source ->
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
    }

    /** GTFS 原生协议族工厂:声明即白名单;准备任务跑在注入的 scope 上。 */
    private fun gtfsFactory(inputs: BackendRuntimeInputs): GtfsBackendFactory =
        GtfsBackendFactory(
            fetcher = KtorFeedFetcher(inputs.httpClient),
            dataDirs = { id -> inputs.gtfsDataDirs(id) },
            scope = inputs.scope,
            clock = inputs.clock,
        )
}
