package io.allbus.core.runtime

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.allbus.core.backend.BackendState
import io.allbus.core.data.LocationProvider
import io.allbus.core.datastore.SettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.io.File
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 后端运行时的装载裁定(docs 工单 08):此前发现/协商逻辑在 AppModule 里,没有任何测试执行。
 * 夹具为内联的最小 JS 插件(runtime/ok、runtime/incompatible、runtime/broken)。
 */
class BackendRuntimeSpec {

    private fun fixtureDir(name: String): File {
        val url = javaClass.classLoader.getResource("runtime/$name")
            ?: error("missing fixture runtime/$name")
        return File(url.toURI())
    }

    /** 夹具 reader:ref → 测试资源目录;缺失 ref 抛 IOException(= 资产缺失,如本机可选插件)。 */
    private fun reader() = io.allbus.core.plugin.PluginContentReader { source, path ->
        File(fixtureDir(source.ref), path).readText(Charsets.UTF_8)
    }

    /** 假引擎:Android library 的 JVM 单测加载不了 QuickJS 原生库,装载路径用桩。 */
    private class StubPlugin : io.allbus.core.backend.LoadedPlugin {
        override suspend fun call(op: String, params: JsonObject): JsonObject = JsonObject(emptyMap())

        override suspend fun evaluateRaw(script: String): String? = null

        override fun close() {
            // 桩无资源
        }
    }

    private val stubEngine = object : io.allbus.core.backend.PluginEngine {
        override suspend fun load(
            source: io.allbus.core.backend.PluginSource,
            manifest: io.allbus.core.backend.BackendManifest,
            host: io.allbus.core.backend.HostFunctions,
        ): io.allbus.core.backend.LoadedPlugin = StubPlugin()
    }

    private fun settingsFor(disabledIds: Set<String> = emptySet()): Pair<SettingsStore, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dir = java.nio.file.Files.createTempDirectory("runtime-spec").toFile()
        val store = SettingsStore(
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(dir, "settings.preferences_pb") },
            ),
        )
        if (disabledIds.isNotEmpty()) {
            runBlocking { disabledIds.forEach { store.setPluginEnabled(it, false) } }
        }
        return store to scope
    }

    private fun assemble(
        bundled: List<BundledPlugin>,
        settings: SettingsStore,
        scope: CoroutineScope,
    ): BackendRuntime = BackendRuntimeFactory().assemble(
        BackendRuntimeInputs(
            bundledPlugins = bundled,
            settings = settings,
            contentReader = reader(),
            engine = stubEngine,
            httpClient = HttpClient(MockEngine { respond("", HttpStatusCode.OK) }),
            gtfsDataDirs = { _ -> java.nio.file.Files.createTempDirectory("gtfs").toFile() },
            installedPluginsDir = { java.nio.file.Files.createTempDirectory("plugins").toFile() },
            location = object : LocationProvider {
                override suspend fun lastKnownLocation(): io.allbus.core.model.GeoPoint? = null
            },
            scope = scope,
            clock = Clock.systemUTC(),
            defaultBackendId = null,
        ),
    )

    @Test
    fun `有效插件被装载并协商为 Active`() = runTest {
        val (settings, scope) = settingsFor()
        try {
            val runtime = assemble(listOf(BundledPlugin("ok", "io.allbus.runtime.ok")), settings, scope)
            val states = runtime.registry.states()
            assertTrue(states.filterIsInstance<BackendState.Active>().any { it.manifest.id.raw == "io.allbus.runtime.ok" })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `协议不兼容的插件以已停用占位,不悄悄消失`() = runTest {
        val (settings, scope) = settingsFor()
        try {
            val runtime = assemble(
                listOf(BundledPlugin("incompatible", "io.allbus.runtime.incompatible")),
                settings,
                scope,
            )
            val states = runtime.registry.states()
            assertTrue(states.filterIsInstance<BackendState.Disabled>().isNotEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `用户停用与无法读取的夹具都被跳过,不产生占位`() = runTest {
        val (settings, scope) = settingsFor(setOf("io.allbus.runtime.ok"))
        try {
            val runtime = assemble(
                listOf(
                    BundledPlugin("ok", "io.allbus.runtime.ok"),
                    BundledPlugin("broken", "io.allbus.runtime.broken"),
                    BundledPlugin("missing", "io.allbus.runtime.missing"),
                ),
                settings,
                scope,
            )
            assertEquals(emptyList<BackendState>(), runtime.registry.states())
            // TransitClient 已装配,查询空注册表返回 Unsupported 而非崩溃
            assertNotNull(runtime.transit)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `重复 id 的夹具只装载一份`() = runTest {
        val (settings, scope) = settingsFor()
        try {
            val runtime = assemble(
                listOf(
                    BundledPlugin("ok", "io.allbus.runtime.ok"),
                    BundledPlugin("broken", "io.allbus.runtime.ok"),
                ),
                settings,
                scope,
            )
            val actives = runtime.registry.states().filterIsInstance<BackendState.Active>()
            assertEquals(1, actives.size)
        } finally {
            scope.cancel()
        }
    }
}
