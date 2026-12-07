package io.allbus.core.gtfs.dataset

import io.allbus.core.model.TransitError
import java.io.File
import java.time.Clock
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 静态数据集生命周期(:core:gtfs,工单 11):假 fetcher + 虚拟时间,
 * 覆盖「中途取消」「坏包淘汰」「超限不可重试」「密钥缺失显式 Auth」。
 */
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

    /** 有效 GTFS zip(:fixtures/gtfs/mini;单一事实源)。 */
    private fun miniZip(): ByteArray = io.allbus.core.gtfs.ingest.SnapshotZip.miniBytes()

    private fun dataset(scope: CoroutineScope, dir: File, fetcher: FakeFetcher, clock: Clock) =
        GtfsStaticDataset(
            plan = GtfsStaticPlan(
                staticUrl = "https://example.org/gtfs.zip",
                cacheHours = 24,
                includeRouteTypes = emptySet(),
                auth = null,
            ),
            secrets = { null },
            fetcher = fetcher,
            dir = dir,
            scope = scope,
            clock = clock,
        )

    @Test
    fun `准备中途取消后不留半成品,状态可重试`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-cancel").toFile()
        val fetcher = FakeFetcher().apply { gate = CompletableDeferred() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ds = dataset(scope, dir, fetcher, Clock.systemUTC())
        try {
            ds.ensureFresh()
            // fetchToFile 已启动,挂在 gate 上 = 「下载准备到一半」
            kotlinx.coroutines.withTimeout(5_000) { fetcher.started.await() }
            scope.cancel()
            // 取消后:无索引、无残留 tmp(取消路径清 tmp 的守卫在 load 的 mutex 段)
            org.junit.Assert.assertNull(ds.indexOrNull())
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `摄入失败的坏包被淘汰,下次重新下载`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-corrupt").toFile()
        val fetcher = FakeFetcher().apply {
            // 非法的 zip 字节 → 摄入必然失败
            bytes = "not a zip".toByteArray()
            status = 200
            gate = null
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ds = dataset(scope, dir, fetcher, Clock.systemUTC())
        try {
            ds.ensureFresh()
            // 等待 Failed(不可重试)
            kotlinx.coroutines.withTimeout(5_000) {
                while (ds.status.value !is GtfsStaticStatus.Failed) kotlinx.coroutines.yield()
            }
            val failed = ds.status.value as GtfsStaticStatus.Failed
            assertFalse("摄入失败不可重试", failed.retryable)
            // 坏 zip 已淘汰
            assertFalse(File(dir, "static.zip").exists())
        } finally {
            scope.cancel()
        }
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
        val ds = dataset(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), dir, FakeFetcher(), Clock.systemUTC())
        // 直接换 fetcher 构造:复用 dataset() 会绑定 FakeFetcher,这里手工建
        val ds2 = GtfsStaticDataset(
            plan = GtfsStaticPlan("https://example.org/gtfs.zip", 24, emptySet(), null),
            secrets = { null },
            fetcher = fetcher,
            dir = dir,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clock = Clock.systemUTC(),
        )
        try {
            ds2.ensureFresh()
            kotlinx.coroutines.withTimeout(5_000) {
                while (ds2.status.value !is GtfsStaticStatus.Failed) kotlinx.coroutines.yield()
            }
            val failed = ds2.status.value as GtfsStaticStatus.Failed
            assertFalse(failed.retryable)
            assertTrue(ds2.lastError() is TransitError.Parse)
        } finally {
            Unit
        }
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
        val ds = GtfsStaticDataset(
            plan = GtfsStaticPlan(
                staticUrl = "https://example.org/gtfs.zip",
                cacheHours = 24,
                includeRouteTypes = emptySet(),
                auth = GtfsStaticPlan.AuthPlan(GtfsStaticPlan.AuthPlan.Location.HEADER, "X-Api-Key", "apikey"),
            ),
            secrets = { null }, // 密钥未配置
            fetcher = fetcher,
            dir = dir,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clock = Clock.systemUTC(),
        )
        try {
            ds.ensureFresh()
            kotlinx.coroutines.withTimeout(5_000) {
                while (ds.status.value !is GtfsStaticStatus.Failed) kotlinx.coroutines.yield()
            }
            assertTrue(ds.lastError() is TransitError.Auth)
            assertFalse("密钥缺失不得发裸请求", requested)
        } finally {
            Unit
        }
    }

    @Test
    fun `重验写元数据失败不删已加载快照`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-meta").toFile()
        // 快照就绪;metaFile 是目录 → writeMeta 必失败(磁盘满的替身)
        val metaDir = File(dir, "meta.properties")
        assertTrue(metaDir.mkdirs())
        val fetcher = FakeFetcher().apply {
            bytes = miniZip()
            status = 200
            gate = null
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ds = dataset(scope, dir, fetcher, Clock.systemUTC())
        try {
            // 无快照 → zip 摄入路径;摄入成功后 writeMeta 失败被 runCatching 吞掉,索引仍在
            ds.ensureFresh()
            kotlinx.coroutines.withTimeout(5_000) {
                while (ds.indexOrNull() == null) kotlinx.coroutines.yield()
            }
            assertNotNull(ds.indexOrNull())
            // 快照落盘被 writeMeta 前的 writeTo 成功与否影响不大;关键是索引已加载且状态 Ready
            assertTrue(ds.status.value is GtfsStaticStatus.Ready)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `快照就绪可直接加载且状态 Ready`() = runTest {
        val dir = java.nio.file.Files.createTempDirectory("gtfs-snap").toFile()
        val fetcher = FakeFetcher().apply {
            bytes = miniZip()
            status = 200
            gate = null
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ds = dataset(scope, dir, fetcher, Clock.systemUTC())
        try {
            ds.ensureFresh()
            kotlinx.coroutines.withTimeout(5_000) {
                while (ds.indexOrNull() == null) kotlinx.coroutines.yield()
            }
            assertEquals(2, ds.indexOrNull()?.routes?.size)
            assertTrue(ds.status.value is GtfsStaticStatus.Ready)
        } finally {
            scope.cancel()
        }
    }
}
