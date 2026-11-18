package io.allbus.core.plugin

import io.allbus.core.backend.AbstractBackend
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.NativeBackendFactory
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PluginSource
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.RequestHook
import io.allbus.core.model.Capability
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 装载分派(docs/gtfs-native.md §6.2):NATIVE manifest 按协议族分派到 NativeBackendFactory,
 * 纯声明式路径**不创建 QuickJS runtime**(I1);QUICKJS 路径行为逐字节不变。
 */
class LoaderDispatchSpec {

    /** 计数引擎:QUICKJS 路径才会被调用;纯声明式 gtfs 包必须保持 0 次(I1)。 */
    private class CountingFakeEngine : io.allbus.core.backend.PluginEngine {
        var loads = 0
        override suspend fun load(
            source: PluginSource,
            manifest: BackendManifest,
            host: io.allbus.core.backend.HostFunctions,
        ): io.allbus.core.backend.LoadedPlugin {
            loads++
            return FakeHookPlugin()
        }
    }

    /** 钩子脚本桩:call 原样回显 q(真实 QuickJS 桥行为在 HookSpec 验证)。 */
    private class FakeHookPlugin : io.allbus.core.backend.LoadedPlugin {
        override suspend fun call(op: String, params: JsonObject): JsonObject = buildJsonObject {
            put("v", 1)
            put("ok", true)
            put("data", params)
        }
        override suspend fun evaluateRaw(script: String): String? = null
        override fun close() = Unit
    }

    /** 录制工厂:记录 create 参数;validate 可编排失败。 */
    private class RecordingFactory(
        private val validateError: String? = null,
        val refinedCaps: Set<Capability> = setOf(Capability.ROUTE_CATALOG, Capability.STOP_ARRIVALS),
    ) : NativeBackendFactory {
        var createCalls = 0
        var lastHook: RequestHook? = null
        var lastConfig: ProviderConfig? = null
        override val protocolFamily = "allbus.gtfs"
        override fun validate(manifest: BackendManifest): TransitOutcome<Unit> =
            validateError?.let { TransitOutcome.Err(io.allbus.core.model.TransitError.Parse(it)) }
                ?: TransitOutcome.Ok(Unit)
        override suspend fun create(
            manifest: BackendManifest,
            config: ProviderConfig,
            hook: RequestHook?,
        ): TransitOutcome<io.allbus.core.backend.TransitBackend> {
            createCalls++
            lastHook = hook
            lastConfig = config
            return TransitOutcome.Ok(StubNativeBackend(manifest.copy(capabilities = refinedCaps)))
        }
    }

    private class StubNativeBackend(manifest: BackendManifest) : AbstractBackend(manifest)

    private fun gtfsReader(entry: String? = null): PluginContentReader = PluginContentReader { _, p ->
        when (p) {
            "plugin.json" -> if (entry == null) {
                """{"id":"io.allbus.gtfs.mini","name":"Mini","version":"1.0.0",
                   "protocol":"allbus.gtfs/1","static":{"url":"https://example.org/gtfs.zip"}}"""
            } else {
                """{"id":"io.allbus.gtfs.mini","name":"Mini","version":"1.0.0",
                   "protocol":"allbus.gtfs/1","static":{"url":"https://example.org/gtfs.zip"},
                   "entry":"$entry","net":["https://login.example/*"]}"""
            }
            else -> "allbus.gtfsAuth({ request: async (req) => req });"
        }
    }

    private val source = PluginSource(PluginSource.SourceKind.ASSET, "gtfs-mini")

    @Test
    fun `纯声明gtfs包_分派工厂_零QuickJS创建`() = runTest {
        val engine = CountingFakeEngine()
        val factory = RecordingFactory()
        val loader = PluginLoader(engine, gtfsReader(), mockHttpClient(), nativeFactories = listOf(factory))
        val install = loader.loadAsset("gtfs-mini").getOrNull()!!
        assertEquals(0, engine.loads) // I1:无 op 派发、无钩子 → 不创建 runtime
        assertEquals(1, factory.createCalls)
        assertNull(factory.lastHook)
        // 协商读 backend.manifest → 工厂派生后的 capabilities 生效
        val state = Negotiation.negotiate(install.backend.manifest)
        assertTrue(state is io.allbus.core.backend.BackendState.Active)
        assertEquals(factory.refinedCaps, (state as io.allbus.core.backend.BackendState.Active).granted)
    }

    @Test
    fun `gtfs包无可用工厂_Parse`() = runTest {
        val loader = PluginLoader(CountingFakeEngine(), gtfsReader(), mockHttpClient(), nativeFactories = emptyList())
        val err = loader.loadAsset("gtfs-mini").errorOrNull()
        assertNotNull(err)
        assertTrue(err!!.message!!.contains("无可用原生驱动"))
    }

    @Test
    fun `工厂validate失败_错误透传`() = runTest {
        val factory = RecordingFactory(validateError = "static.url 必填")
        val loader = PluginLoader(CountingFakeEngine(), gtfsReader(), mockHttpClient(), nativeFactories = listOf(factory))
        val err = loader.loadAsset("gtfs-mini").errorOrNull()
        assertTrue(err!!.message!!.contains("static.url 必填"))
    }

    @Test
    fun `未知协议族_无工厂_Parse永不执行JS`() = runTest {
        val reader = PluginContentReader { _, p ->
            if (p == "plugin.json") {
                """{"id":"x","name":"x","version":"1","protocol":"allbus.mystery/1","static":{}}"""
            } else {
                ""
            }
        }
        val loader = PluginLoader(CountingFakeEngine(), reader, mockHttpClient(), nativeFactories = emptyList())
        assertTrue(loader.loadAsset("gtfs-mini").errorOrNull() is io.allbus.core.model.TransitError.Parse)
    }

    @Test
    fun `gtfs包带entry_创建钩子runtime_钩子传入工厂`() = runTest {
        val engine = CountingFakeEngine()
        val factory = RecordingFactory()
        val loader = PluginLoader(engine, gtfsReader("auth.js"), mockHttpClient(), nativeFactories = listOf(factory))
        loader.loadAsset("gtfs-mini").getOrNull()!!
        assertEquals(1, engine.loads) // 仅钩子脚本,无 op 派发
        assertEquals(1, factory.createCalls)
        assertNotNull(factory.lastHook)
    }

    @Test
    fun `config合成_SECRET流入工厂`() = runTest {
        val reader = PluginContentReader { _, p ->
            when (p) {
                "plugin.json" ->
                    """{"id":"io.allbus.gtfs.mini","name":"Mini","version":"1.0.0",
                    "protocol":"allbus.gtfs/1","static":{"url":"https://example.org/gtfs.zip"},
                    "auth":{"in":"query","name":"apikey","setting":"apiKey"},
                    "settings":[{"key":"apiKey","title":"Key","kind":"SECRET","required":true}]}"""
                else -> ""
            }
        }
        val factory = RecordingFactory()
        val loader = PluginLoader(
            CountingFakeEngine(),
            reader,
            mockHttpClient(),
            configResolver = { ProviderConfig(secrets = mapOf("apiKey" to "s3cret")) },
            nativeFactories = listOf(factory),
        )
        loader.loadAsset("gtfs-mini").getOrNull()!!
        assertEquals("s3cret", factory.lastConfig!!.secret("apiKey"))
    }

    @Test
    fun `transit路径回归_仍走引擎`() = runTest {
        val engine = CountingFakeEngine()
        val loader = PluginLoader(engine, inlinePluginReader("// noop"), mockHttpClient())
        val install = loader.loadAsset("demo").getOrNull()!!
        assertEquals(EngineKind.QUICKJS, install.manifest.engine)
        assertEquals(1, engine.loads)
    }
}
