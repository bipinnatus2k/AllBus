package io.allbus.core.plugin.gtfs

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendPreparation
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.NativeBackendFactory
import io.allbus.core.backend.PreparationReporter
import io.allbus.core.gtfs.dataset.FeedRequest
import io.allbus.core.gtfs.dataset.FeedResponse
import io.allbus.core.gtfs.dataset.GtfsFeedFetcher
import io.allbus.core.gtfs.ingest.SnapshotZip
import io.allbus.core.gtfs.ingest.StationHierarchyFixtures
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.FareQuery
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设备壳(docs/gtfs-native.md §8):create→Ready 流转、六 op 错误矩阵、401 分层、
 * 单 feed 失败隔离、close 停用。FakeFetcher 回放字节,零公网;
 * 准备任务跑在真实 IO scope(与生产装配同语义),用轮询等待就绪。
 */
class GtfsBackendSpec {

    // ── 测试设施 ──

    private class MutableClock(var nowMs: Long = 1_782_950_400_000L) : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = Instant.ofEpochMilli(nowMs)
    }

    private class FakeFetcher : GtfsFeedFetcher {
        val scripts = mutableMapOf<String, (FeedRequest) -> FeedResponse>()
        val calls = mutableListOf<String>()
        var progressCalls = 0
        override suspend fun fetch(request: FeedRequest, onProgress: ((Long, Long?) -> Unit)?): FeedResponse {
            calls += request.url
            val s = scripts[request.url] ?: error("无脚本: ${request.url}")
            onProgress?.invoke(1000, 2000)
            progressCalls++
            return s(request)
        }
    }

    private fun manifest(json: String): BackendManifest {
        val obj = Json.parseToJsonElement(json) as JsonObject
        return io.allbus.core.backend.PluginManifestParser().parse(obj).getOrNull()!!
    }

    private val gtfsJson = """
        {"id":"io.allbus.gtfs.mini","name":"Mini","version":"1.0.0","protocol":"allbus.gtfs/1",
         "static":{"url":"https://feed.example/gtfs.zip"},
         "feeds":[{"url":"https://feed.example/rt.pb"}],
         "attribution":"Data: Mini"}
    """.trimIndent()

    // 微型 wire 编码器(与 GtfsRtDecoderSpec 同源)
    private fun varint(v: Long): ByteArray {
        var x = v
        val out = ArrayList<Byte>(10)
        while (true) {
            if (x and 0x7F.inv() == 0L) {
                out.add(x.toByte())
                break
            }
            out.add(((x and 0x7F) or 0x80).toByte())
            x = x ushr 7
        }
        return out.toByteArray()
    }

    private fun tag(field: Int, wire: Int) = varint((field.toLong() shl 3) or wire.toLong())

    private fun msg(field: Int, body: ByteArray) = tag(field, 2) + varint(body.size.toLong()) + body

    private fun str(field: Int, value: String) = msg(field, value.toByteArray(Charsets.UTF_8))

    private fun uint(field: Int, v: Long) = tag(field, 0) + varint(v)

    private fun rtFeedBytes(tripId: String, stopId: String, arrivalSec: Long): ByteArray {
        // FeedEntity{1 id, 3 trip_update{1 trip{1 trip_id}, 2 stop_time_update{4 stop_id, 2 arrival{2 time}}}}
        val stu = str(4, stopId) + msg(2, uint(2, arrivalSec))
        val tu = msg(1, str(1, tripId)) + msg(2, stu)
        return msg(1, uint(3, 1_782_950_400L)) + msg(2, str(1, "e1") + msg(3, tu))
    }

    private fun rtTripModificationBytes(): ByteArray {
        // FeedEntity.trip_modifications=8{1 selected_trips{1 trip_ids}, 4 modifications{1 start_selector{2 stop_id}}}
        val selector = str(2, "S1")
        val modification = msg(1, selector) + msg(4, str(2, "S4"))
        val selected = str(1, "T1")
        val tripModifications = msg(1, selected) + msg(4, modification)
        return msg(1, uint(3, 1_782_950_400L)) + msg(2, str(1, "tm") + msg(8, tripModifications))
    }

    private fun tempDir(): File = File.createTempFile("gtfs-data", "").let {
        it.delete()
        it.mkdirs()
        it
    }

    /** 等待准备态就绪(真实时间轮询;准备任务在真实 IO scope 上)。 */
    private fun awaitPrep(backend: PreparationReporter): BackendPreparation {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            (backend.preparation() as? BackendPreparation.Ready)?.let { return it }
            (backend.preparation() as? BackendPreparation.Failed)?.let { return it }
            Thread.sleep(20)
        }
        error("准备态超时: ${backend.preparation()}")
    }

    // ── 用例 ──

    @Test
    fun `create到Ready_精化能力_六op工作`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, SnapshotZip.miniBytes()) }
            scripts["https://feed.example/rt.pb"] = { FeedResponse(200, null, null, rtFeedBytes("T1", "S2", 1_782_950_460L)) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!

        // 工厂精化:派生能力 + pollHint 落在 backend.manifest(协商读它)
        assertEquals(EngineKind.NATIVE, backend.manifest.engine)
        assertTrue(Capability.ROUTE_REALTIME in backend.manifest.capabilities)
        assertTrue(Capability.NOTICES in backend.manifest.capabilities)
        assertEquals(15, backend.manifest.pollHintSeconds[Capability.ROUTE_REALTIME])

        val prep = awaitPrep(backend as PreparationReporter)
        assertTrue("实际: $prep", prep is BackendPreparation.Ready)

        assertEquals(2, backend.routeCatalog(null).getOrNull()!!.size)
        assertEquals(2, backend.routeDetail(RouteId("R1")).getOrNull()!!.directions.size)
        assertEquals(2, backend.stopSearch("广场").getOrNull()!!.size)
        // RT:预测 T1 → S2(NOW+60s → 1 分钟)
        val arrivals = backend.stopArrivals(StopId("S2"), null, null).getOrNull()!!
        assertTrue(arrivals.routes.flatMap { it.arrivals }.isNotEmpty())
        // rtFeedBytes 只有 trip_update,无 vehicle_position → 线路实时 Ok 空(合并 feed 里 VP 缺)
        assertTrue(backend.routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()?.vehicles?.isEmpty() == true)
        assertEquals(0, backend.notices(0, 20).getOrNull()!!.items.size) // 无 alert 实体 → Ok 空页

        scope.cancel()
        (backend as AutoCloseable).close()
    }

    /**
     * 审查修复(S4):派生能力并入可见 manifest 也必须重过一次协商(manifest 即协商)——
     * 协商后的 Active.manifest.capabilities 才是 TransitClient.supports/capabilities 读到的视图。
     */
    @Test
    fun `派生能力并入后经协商写回_可见manifest与协商一致`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, SnapshotZip.miniBytes()) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!

        val prep = awaitPrep(backend as PreparationReporter)
        assertTrue("实际: $prep", prep is BackendPreparation.Ready)

        // 派生能力已在 backend.manifest(协商视图)里,而非绕过协商只改内部 manifest
        assertTrue(Capability.ROUTE_REALTIME in backend.manifest.capabilities)
        // 协商态:重新 negotiate 得到的 Active manifest 应与 backend.manifest 一致
        val renegotiated = io.allbus.core.backend.Negotiation.negotiate(backend.manifest)
        assertTrue(renegotiated is BackendState.Active)
        assertEquals(backend.manifest.capabilities, (renegotiated as BackendState.Active).manifest.capabilities)

        scope.cancel()
        (backend as AutoCloseable).close()
    }

    @Test
    fun `stationDetail_层级站点_平台路径楼层`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] =
                { FeedResponse(200, null, null, StationHierarchyFixtures.bytes()) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        awaitPrep(backend as PreparationReporter)

        // 站台 → 父车站;平台/出入口/路径/楼层全部可见
        val info = backend.stationDetail(StopId("S2")).getOrNull()!!
        assertEquals("S0", info.station.id.raw)
        assertEquals(listOf("S1", "S2", "S3", "S4"), info.platforms.map { it.id.raw })
        assertEquals(listOf("E1"), info.entrances.map { it.id.raw })
        assertEquals(3, info.pathways.size)
        assertEquals(listOf("L0", "L1", "L2"), info.levels.map { it.id })
        // 未知站点 → Empty(与 routeDetail 同语义)
        assertTrue(backend.stationDetail(StopId("NOPE")).errorOrNull() is TransitError.Empty)

        scope.cancel()
        (backend as AutoCloseable).close()
    }

    @Test
    fun `静态401_Auth与失败卡片`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(401, null, null, ByteArray(0)) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        val prep = awaitPrep(backend as PreparationReporter)
        assertTrue(prep is BackendPreparation.Failed && !prep.retryable)
        val err = backend.routeCatalog(null).errorOrNull()
        assertTrue("实际: $err", err is TransitError.Auth)
        scope.cancel()
    }

    @Test
    fun `zip损坏_Parse_不可重试`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, "not a zip".toByteArray()) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        val prep = awaitPrep(backend as PreparationReporter)
        assertTrue(prep is BackendPreparation.Failed && !prep.retryable)
        assertTrue(backend.routeCatalog(null).errorOrNull() is TransitError.Parse)
        scope.cancel()
    }

    @Test
    fun `单feed失败隔离_到站与公告继续`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, SnapshotZip.miniBytes()) }
            scripts["https://feed.example/rt.pb"] = { FeedResponse(500, null, null, ByteArray(0)) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        awaitPrep(backend as PreparationReporter)
        // 线路实时:RT feed 500 → Network(30s)
        val err = backend.routeRealtime(RouteId("R1"), DirectionId("0")).errorOrNull()
        assertTrue("实际: $err", err is TransitError.Network && err.retryAfterMs == 30_000L)
        // 到站:降级时刻表(不惩罚)
        assertTrue(backend.stopArrivals(StopId("S2"), null, null).getOrNull()!!.routes.isNotEmpty())
        // 公告:无 alert 数据 → Ok 空页
        assertEquals(0, backend.notices(0, 20).getOrNull()!!.items.size)
        scope.cancel()
    }

    @Test
    fun `close_后端停用`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, SnapshotZip.miniBytes()) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        awaitPrep(backend as PreparationReporter)
        (backend as AutoCloseable).close()
        val err = backend.routeCatalog(null).errorOrNull()
        assertTrue(err is TransitError.Network && err.message!!.contains("停用"))
        scope.cancel()
    }

    @Test
    fun `快照重用_重启免重下`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, SnapshotZip.miniBytes()) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dir = tempDir()
        val factory = GtfsBackendFactory(fetcher, { dir }, scope, MutableClock())
        val first = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        awaitPrep(first as PreparationReporter)
        (first as AutoCloseable).close()
        val zipCalls = fetcher.calls.count { it.endsWith("gtfs.zip") }
        // 新后端同目录:快照直接加载,不再下载 zip
        val second = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        awaitPrep(second as PreparationReporter)
        assertEquals(zipCalls, fetcher.calls.count { it.endsWith("gtfs.zip") })
        assertEquals(2, second.routeCatalog(null).getOrNull()!!.size)
        scope.cancel()
    }

    // ── 票价 ──

    private fun fareZip(): ByteArray = SnapshotZip.miniBytes(
        mapOf(
            "fare_attributes.txt" to """
                fare_id,price,currency_type,payment_method,transfers,transfer_duration
                F1,1.50,CNY,0,1,5400
            """.trimIndent() + "\n",
            "fare_rules.txt" to "fare_id,route_id\nF1,R1\n",
        ),
    )

    private fun awaitCapabilities(backend: io.allbus.core.backend.TransitBackend, vararg caps: Capability) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            if (caps.all { it in backend.manifest.capabilities }) return
            Thread.sleep(20)
        }
        error("能力未派生: 期望 $caps,实际 ${backend.manifest.capabilities}")
    }

    @Test
    fun `票价能力摄入后并入manifest_fareQuote按v1回落`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, fareZip()) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        awaitPrep(backend as PreparationReporter)
        awaitCapabilities(backend, Capability.FARE_INFO, Capability.FARE_QUOTE)

        val quote = backend.fareQuote(FareQuery(StopId("S1"), StopId("S3"), RouteId("R1"))).getOrNull()!!
        assertEquals(1.5, quote.amount!!, 0.0001)
        assertEquals("1.50", quote.amountText)
        assertEquals("CNY", quote.currency)
        assertEquals(1, quote.transferCount)

        // 路线详情同时带结构化摘要与旧 fare 字符串
        val dir = backend.routeDetail(RouteId("R1")).getOrNull()!!.directions.first()
        assertEquals(1.5, dir.fareInfo!!.amount!!, 0.0001)
        assertEquals("1.50 CNY", dir.fare)
        scope.cancel()
    }

    @Test
    fun `无票价feed_fareQuote返回Unsupported且能力不派生`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, SnapshotZip.miniBytes()) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        awaitPrep(backend as PreparationReporter)
        assertTrue(Capability.FARE_INFO !in backend.manifest.capabilities)
        assertTrue(Capability.FARE_QUOTE !in backend.manifest.capabilities)
        assertTrue(Capability.FREQUENCY_INFO !in backend.manifest.capabilities)
        val err = backend.fareQuote(FareQuery(StopId("S1"), StopId("S3"), RouteId("R1"))).errorOrNull()
        assertTrue(err is TransitError.Unsupported)
        assertEquals(Capability.FARE_QUOTE, (err as TransitError.Unsupported).capability)
        scope.cancel()
    }

    @Test
    fun `频率制feed_FREQUENCY_INFO摄入后派生`() = runTest {
        val freqZip = SnapshotZip.miniBytes(
            mapOf(
                "frequencies.txt" to """
                    trip_id,start_time,end_time,headway_secs,exact_times
                    T5,10:00:00,12:00:00,600,0
                """.trimIndent() + "\n",
            ),
        )
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, freqZip) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        awaitPrep(backend as PreparationReporter)
        awaitCapabilities(backend, Capability.FREQUENCY_INFO)
        val dir = backend.routeDetail(RouteId("R2")).getOrNull()!!.directions.single()
        assertEquals(600, dir.frequency!!.headwaySeconds)
        scope.cancel()
    }

    @Test
    fun `trip_modifications随RT feed进入线路实时`() = runTest {
        val fetcher = FakeFetcher().apply {
            scripts["https://feed.example/gtfs.zip"] = { FeedResponse(200, null, null, SnapshotZip.miniBytes()) }
            scripts["https://feed.example/rt.pb"] = { FeedResponse(200, null, null, rtTripModificationBytes()) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = GtfsBackendFactory(fetcher, { tempDir() }, scope, MutableClock())
        val backend = factory.create(manifest(gtfsJson), io.allbus.core.backend.ProviderConfig(), null).getOrNull()!!
        awaitPrep(backend as PreparationReporter)
        assertTrue(Capability.TRIP_MODIFICATIONS in backend.manifest.capabilities)
        val rt = backend.routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!
        val m = rt.modifications.single()
        assertEquals(listOf("T1"), m.tripIds)
        assertEquals("S1", m.replacedStopIds.single().raw)
        assertEquals("S4", m.replacementStops.single().stop.stopId.raw)
        assertEquals("南门", m.replacementStops.single().stop.name)
        scope.cancel()
    }
}
