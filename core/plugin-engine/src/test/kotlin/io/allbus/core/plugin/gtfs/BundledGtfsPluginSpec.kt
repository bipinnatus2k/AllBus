package io.allbus.core.plugin.gtfs

import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendPreparation
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.HostFunctions
import io.allbus.core.backend.LoadedPlugin
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PluginEngine
import io.allbus.core.backend.PluginSource
import io.allbus.core.backend.PreparationReporter
import io.allbus.core.gtfs.dataset.FeedRequest
import io.allbus.core.gtfs.dataset.FeedResponse
import io.allbus.core.gtfs.dataset.GtfsFeedFetcher
import io.allbus.core.gtfs.ingest.SnapshotZip
import io.allbus.core.model.Capability
import io.allbus.core.model.RouteId
import io.allbus.core.plugin.PluginLoader
import io.allbus.core.plugin.classpathPluginReader
import io.allbus.core.plugin.mockHttpClient
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置真实示例(docs/gtfs-native.md §5):`plugins/gtfs-elk` 仅一个 plugin.json。
 * 纯声明式装载 → 宿主派生能力 → 工厂下载/摄入/查询;QuickJS runtime 零次创建(I1)。
 * 网络用 FakeFetcher 回放 mini 静态包,零公网;真实源验收走 manual-e2e-checklist。
 */
class BundledGtfsPluginSpec {

    private class CountingEngine : PluginEngine {
        var loads = 0
        override suspend fun load(source: PluginSource, manifest: BackendManifest, host: HostFunctions): LoadedPlugin {
            loads++
            error("纯声明式 gtfs 包不得创建 QuickJS runtime")
        }
    }

    private class FakeFetcher : GtfsFeedFetcher {
        val scripts = mutableMapOf<String, (FeedRequest) -> FeedResponse>()
        override suspend fun fetch(request: FeedRequest, onProgress: ((Long, Long?) -> Unit)?): FeedResponse {
            onProgress?.invoke(1000, 2000)
            val script = scripts[request.url] ?: error("无脚本: ${request.url}")
            return script(request)
        }
    }

    private class MutableClock : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = Instant.ofEpochMilli(1_782_950_400_000L)
    }

    private fun tempDir(): File = File.createTempFile("gtfs-elk-data", "").let {
        it.delete()
        it.mkdirs()
        it
    }

    private fun awaitPrep(backend: PreparationReporter): BackendPreparation {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            (backend.preparation() as? BackendPreparation.Ready)?.let { return it }
            (backend.preparation() as? BackendPreparation.Failed)?.let { return it }
            Thread.sleep(20)
        }
        error("准备态超时: ${backend.preparation()}")
    }

    @Test
    fun `内置gtfs示例_纯声明装载_能力派生_六op走通_零JS`() = runTest {
        val engine = CountingEngine()
        val fetcher = FakeFetcher().apply {
            scripts["https://mkuran.pl/gtfs/elk.zip"] = { FeedResponse(200, null, null, SnapshotZip.miniBytes()) }
            scripts["https://mkuran.pl/gtfs/elk.pb"] = { FeedResponse(500, null, null, ByteArray(0)) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val loader = PluginLoader(
            engine = engine,
            contentReader = classpathPluginReader(),
            httpClient = mockHttpClient(),
            nativeFactories = listOf(factory),
        )

        val install = loader.loadAsset("gtfs-elk").getOrNull()!!
        try {
            assertEquals("io.allbus.gtfs.elk", install.manifest.id.raw)
            assertEquals(EngineKind.NATIVE, install.manifest.engine)
            assertEquals(0, engine.loads) // I1:纯声明式路径不创建 QuickJS
            // 作者 manifest 不写 capabilities:协商仍 Active,能力在工厂 create 后派生
            assertTrue(Negotiation.negotiate(install.manifest) is BackendState.Active)

            // 声明即真相:静态四能力 + kind=all → ROUTE_REALTIME + NOTICES
            val caps = install.backend.manifest.capabilities
            assertTrue(
                caps.containsAll(
                    listOf(
                        Capability.ROUTE_CATALOG,
                        Capability.ROUTE_DETAIL,
                        Capability.STOP_ARRIVALS,
                        Capability.STOP_SEARCH,
                        Capability.ROUTE_REALTIME,
                        Capability.NOTICES,
                    ),
                ),
            )
            assertEquals(15, install.backend.manifest.pollHintSeconds[Capability.ROUTE_REALTIME])
            assertEquals(300, install.backend.manifest.pollHintSeconds[Capability.NOTICES])

            val prep = awaitPrep(install.backend as PreparationReporter)
            assertTrue("实际: $prep", prep is BackendPreparation.Ready)

            assertEquals(2, install.backend.routeCatalog(null).getOrNull()!!.size)
            assertEquals(2, install.backend.routeDetail(RouteId("R1")).getOrNull()!!.directions.size)
            assertEquals(2, install.backend.stopSearch("广场").getOrNull()!!.size)
        } finally {
            install.close()
            scope.cancel()
        }
    }
}
