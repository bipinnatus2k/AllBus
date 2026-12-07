package io.allbus.core.gtfs.dataset

import io.allbus.core.gtfs.ingest.SnapshotZip
import io.allbus.core.model.TransitError
import java.io.File
import java.time.Clock
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 静态数据集生命周期(:core:gtfs,工单 11):假 fetcher + runTest 虚拟调度
 * (dataset 的后台任务跑在测试 scope 上,`runCurrent`/`advanceTimeBy` 推进,无真实等待)。
 * 覆盖「中途取消」「坏包淘汰」「超限不可重试」「密钥缺失显式 Auth」「重验失败不删快照」。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GtfsStaticDatasetSpec {

    /** 可控假 fetcher:脚本化响应;挂起点用 [gate] 测中途取消。 */
    private class FakeFetcher : GtfsFeedFetcher {
        var gate: CompletableDeferred<Unit>? = null
        var bytes: ByteArray = ByteArray(0)
        var status: Int = 200
        var started = CompletableDeferred<Unit>()

        override suspend fun fetch(
            request: FeedRequest,
            onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)?,
        ): FeedResponse = FeedResponse(status, null, null, bytes)

        override suspend fun fetchToFile(
            request: FeedRequest,
            file: File,
            onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)?,
        ): FeedResponse {
            started.complete(Unit)
            gate?.await()
            if (status == 200) file.writeBytes(bytes)
            return FeedResponse(status, "etag-1", null, ByteArray(0))
        }
    }

    /** 有效 GTFS zip(:fixtures/gtfs/mini;单一事实源,与 GtfsIngestorSpec 同源)。 */
    private fun miniZip(): ByteArray = SnapshotZip.miniBytes()

    /** 常量时钟(重验按 fetchedAt 年龄判定;测试需要时用可变时钟)。 */
    private fun clockAt(epochMs: Long): Clock =
        Clock.fixed(java.time.Instant.ofEpochMilli(epochMs), ZoneOffset.UTC)

    private fun dataset(
        scope: kotlinx.coroutines.CoroutineScope,
        dir: File,
        fetcher: GtfsFeedFetcher,
        clock: Clock,
        auth: GtfsStaticPlan.AuthPlan? = null,
        secrets: (String) -> String? = { null },
    ) = GtfsStaticDataset(
        plan = GtfsStaticPlan(
            staticUrl = "https://example.org/gtfs.zip",
            cacheHours = 24,
            includeRouteTypes = emptySet(),
            auth = auth,
        ),
        secrets = secrets,
        fetcher = fetcher,
        dir = dir,
        scope = scope,
        clock = clock,
    )

    /** 等待状态到达(虚拟调度下每轮 runCurrent 推进后台任务)。 */
    private suspend fun kotlinx.coroutines.test.TestScope.awaitStatus(
        ds: GtfsStaticDataset,
        predicate: (GtfsStaticStatus?) -> Boolean,
    ) {
        withTimeout(5_000) {
            while (!predicate(ds.status.value)) {
                runCurrent()
                delay(1)
            }
        }
    }

    @Test
    fun `准备中途取消后不留半成品`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-cancel").toFile()
        val fetcher = FakeFetcher().apply { gate = CompletableDeferred() }
        val ds = dataset(backgroundScope, dir, fetcher, Clock.systemUTC())
        ds.ensureFresh()
        // fetchToFile 已启动,挂在 gate 上 = 「下载准备到一半」
        withTimeout(5_000) { fetcher.started.await() }
        backgroundScope.cancel()
        runCurrent()
        assertNull(ds.indexOrNull())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `摄入失败的坏包被淘汰,下次重新下载`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-corrupt").toFile()
        val fetcher = FakeFetcher().apply {
            bytes = "not a zip".toByteArray()
            status = 200
            gate = null
        }
        val ds = dataset(backgroundScope, dir, fetcher, Clock.systemUTC())
        ds.ensureFresh()
        awaitStatus(ds) { it is GtfsStaticStatus.Failed }
        val failed = ds.status.value as GtfsStaticStatus.Failed
        assertFalse("摄入失败不可重试", failed.retryable)
        assertFalse(File(dir, "static.zip").exists())
    }

    @Test
    fun `下载体积超限归为不可重试(docs 无重试)`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-oversize").toFile()
        val fetcher = object : GtfsFeedFetcher {
            override suspend fun fetch(request: FeedRequest, onProgress: ((Long, Long?) -> Unit)?) =
                FeedResponse(200, null, null, ByteArray(0))

            override suspend fun fetchToFile(request: FeedRequest, file: File, onProgress: ((Long, Long?) -> Unit)?) =
                throw FeedTooLargeException(request.maxBytes ?: 0, request.url)
        }
        val ds = dataset(backgroundScope, dir, fetcher, Clock.systemUTC())
        ds.ensureFresh()
        awaitStatus(ds) { it is GtfsStaticStatus.Failed }
        val failed = ds.status.value as GtfsStaticStatus.Failed
        assertFalse(failed.retryable)
        assertTrue(ds.lastError() is TransitError.Parse)
    }

    @Test
    fun `声明了鉴权但密钥缺失时显式报 Auth,不发裸请求`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-auth").toFile()
        var requested = false
        val fetcher = object : GtfsFeedFetcher {
            override suspend fun fetch(request: FeedRequest, onProgress: ((Long, Long?) -> Unit)?) =
                FeedResponse(200, null, null, ByteArray(0))

            override suspend fun fetchToFile(request: FeedRequest, file: File, onProgress: ((Long, Long?) -> Unit)?): FeedResponse {
                requested = true
                return FeedResponse(200, null, null, ByteArray(0))
            }
        }
        val ds = dataset(
            backgroundScope,
            dir,
            fetcher,
            Clock.systemUTC(),
            auth = GtfsStaticPlan.AuthPlan(GtfsStaticPlan.AuthPlan.Location.HEADER, "X-Api-Key", "apikey"),
        )
        ds.ensureFresh()
        awaitStatus(ds) { it is GtfsStaticStatus.Failed }
        assertTrue(ds.lastError() is TransitError.Auth)
        assertFalse("密钥缺失不得发裸请求", requested)
    }

    @Test
    fun `快照就绪可直接加载且状态 Ready`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-snap").toFile()
        val fetcher = FakeFetcher().apply {
            bytes = miniZip()
            status = 200
            gate = null
        }
        val ds = dataset(backgroundScope, dir, fetcher, Clock.systemUTC())
        ds.ensureFresh()
        withTimeout(5_000) {
            while (ds.indexOrNull() == null) {
                runCurrent()
                delay(1)
            }
        }
        assertEquals(2, ds.indexOrNull()?.routes?.size)
        assertTrue(ds.status.value is GtfsStaticStatus.Ready)
    }

    @Test
    fun `重验摄入失败不删已加载快照(evictOnFail=false)`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-reval").toFile()
        // 先全量下载成功(好包),让快照与 meta 落地
        val goodFetcher = FakeFetcher().apply {
            bytes = miniZip()
            status = 200
            gate = null
        }
        val startMs = 1_700_000_000_000L
        var nowMs = startMs
        var ds = dataset(backgroundScope, dir, goodFetcher, clockAt(nowMs))
        ds.ensureFresh()
        withTimeout(5_000) {
            while (ds.indexOrNull() == null) {
                runCurrent()
                delay(1)
            }
        }
        assertNotNull(ds.indexOrNull())
        assertTrue(File(dir, "snapshot.bin").exists())
        assertTrue(File(dir, "static.zip").exists())
        // 25 小时后重验:返回坏包;已加载快照必须保留
        nowMs = startMs + 25L * 3_600_000
        val badFetcher = FakeFetcher().apply {
            bytes = "not a zip".toByteArray()
            status = 200
            gate = null
        }
        ds = dataset(backgroundScope, dir, badFetcher, clockAt(nowMs))
        ds.ensureFresh()
        awaitStatus(ds) { it is GtfsStaticStatus.Failed }
        // 快照与 zip 都在(重验失败 = 保留先前成功状态;工单 11 核对项 1/2 的边界)
        assertTrue("重验失败不得删快照", File(dir, "snapshot.bin").exists())
        assertTrue("重验失败不得删缓存 zip", File(dir, "static.zip").exists())
        // 内存索引也仍是旧的好数据
        assertEquals(2, ds.indexOrNull()?.routes?.size)
    }
}
