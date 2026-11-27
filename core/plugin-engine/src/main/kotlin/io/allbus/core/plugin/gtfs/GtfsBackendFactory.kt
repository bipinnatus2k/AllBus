package io.allbus.core.plugin.gtfs

import io.allbus.core.backend.AbstractBackend
import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendPreparation
import io.allbus.core.backend.CoverageReporter
import io.allbus.core.backend.CoverageSource
import io.allbus.core.backend.NativeBackendFactory
import io.allbus.core.backend.PreparationReporter
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.RequestHook
import io.allbus.core.backend.TransitBackend
import io.allbus.core.gtfs.index.GtfsStaticIndex
import io.allbus.core.gtfs.query.GtfsQueryEngine
import io.allbus.core.gtfs.query.GtfsRtSnapshot
import io.allbus.core.gtfs.query.RtNeed
import io.allbus.core.gtfs.rt.GtfsRtDecoder
import io.allbus.core.gtfs.rt.RtFeed
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.flatMap
import io.allbus.core.model.map
import java.io.File
import java.time.Clock
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 每插件私有数据目录(下载缓存 + 快照);生产 filesDir/gtfs/<id>,测试临时目录。 */
fun interface GtfsDataDirs {
    fun dirFor(backendId: BackendId): File
}

/**
 * GTFS 原生协议族工厂(docs/gtfs-native.md §8):create 快速返回(惰性准备),
 * 重活在注入 scope 上做;未就绪的调用以 Err(Network) 自愈(PollEngine 节奏驱动重试)。
 */
class GtfsBackendFactory(
    private val fetcher: GtfsFeedFetcher,
    private val dataDirs: GtfsDataDirs,
    private val scope: CoroutineScope,
    private val clock: Clock,
) : NativeBackendFactory {

    override val protocolFamily: String = GtfsSpec.FAMILY

    override fun validate(manifest: BackendManifest): TransitOutcome<Unit> = GtfsSpec.validate(manifest)

    override suspend fun create(
        manifest: BackendManifest,
        config: ProviderConfig,
        hook: RequestHook?,
    ): TransitOutcome<TransitBackend> {
        val spec = when (val parsed = GtfsSpec.ofOutcome(manifest)) {
            is TransitOutcome.Ok -> parsed.value
            is TransitOutcome.Err -> return TransitOutcome.Err(parsed.error)
        }
        val refined = manifest.copy(capabilities = spec.derivedCaps, pollHintSeconds = spec.pollHints)
        val auth = AuthValues(config) // SECRET 每次按名解析(宿主持有,不进日志)
        val backend = GtfsBackend(
            manifest = refined,
            spec = spec,
            auth = auth,
            fetcher = fetcher,
            dataDir = dataDirs.dirFor(manifest.id),
            scope = scope,
            clock = clock,
            hook = hook,
        )
        backend.start()
        return TransitOutcome.Ok(backend)
    }

    /** SECRET 按名解析(每次调用读取,密钥变更经 reload 生效)。 */
    class AuthValues(private val config: ProviderConfig) {
        fun secret(key: String): String? = config.secret(key)
    }
}

/** 已解密的 feed 鉴权注入(仅宿主内存在)。 */

internal class GtfsBackend(
    manifest: BackendManifest,
    private val spec: GtfsSpec,
    auth: GtfsBackendFactory.AuthValues,
    fetcher: GtfsFeedFetcher,
    dataDir: File,
    scope: CoroutineScope,
    private val clock: Clock,
    private val hook: RequestHook?,
) : AbstractBackend(manifest), PreparationReporter, CoverageReporter, AutoCloseable {

    private val hooked = HookedFetcher(fetcher, hook)
    private val static = GtfsStaticStore(spec, auth, hooked, dataDir, scope, clock)
    private val rt = GtfsRealtimeStore(spec, auth, hooked, clock)
    private val closed = AtomicBoolean(false)

    private val rtSource = io.allbus.core.gtfs.query.RtSource { needs -> rt.snapshot(needs) }

    /** 引擎按就绪索引构建(廉价:仅持引用;时间归宿主 clock)。 */
    private fun engine(idx: GtfsStaticIndex) = GtfsQueryEngine(idx, rtSource, clock)

    fun start() = static.ensureFresh()

    override fun preparation(): BackendPreparation? = static.preparation.value

    /**
     * 覆盖元数据(docs/multi-backend.md §6.4):静态索引未就绪 → null(路由按"尚未知情"处理,
     * 不当作无覆盖);就绪后从 stops 派生 bbox(索引内按需缓存一次)。
     * 作者若在 manifest 声明了 `scope.bounds`,由 BackendRegistry 优先采纳声明值。
     */
    override fun coverage(): BackendCoverage? {
        if (closed.get()) return null
        val idx = static.indexOrNull() ?: return null
        val bounds = idx.coverageBounds() ?: return null
        return BackendCoverage(
            bounds = bounds,
            cityLabel = idx.feedInfo.agencyName,
            source = CoverageSource.DERIVED,
        )
    }

    private fun guard(): TransitError? =
        if (closed.get()) TransitError.Network(retryAfterMs = null, message = "后端已停用") else null

    private suspend fun requireStatic(): TransitOutcome<GtfsStaticIndex> {
        guard()?.let { return TransitOutcome.Err(it) }
        static.ensureFresh() // 未就绪/可重试失败 → 惰性单飞重试(PollEngine 节奏驱动)
        val idx = static.index()
        if (idx != null) return TransitOutcome.Ok(idx)
        return TransitOutcome.Err(static.lastStaticError() ?: TransitError.Network(retryAfterMs = 2_000, message = "静态数据准备中"))
    }

    override suspend fun routeCatalog(query: String?): TransitOutcome<List<io.allbus.core.model.RouteSummary>> =
        requireStatic().map { it.routes(query) }

    override suspend fun routeDetail(routeId: io.allbus.core.model.RouteId): TransitOutcome<io.allbus.core.model.RouteDetail> =
        requireStatic().flatMap { idx ->
            idx.routeDetail(routeId)?.let { TransitOutcome.Ok(it) } ?: TransitOutcome.Err(TransitError.Empty)
        }

    override suspend fun stopSearch(query: String): TransitOutcome<List<io.allbus.core.model.StopSummary>> =
        requireStatic().map { it.stops(query) }

    override suspend fun stopNearby(
        center: io.allbus.core.model.GeoPoint,
        limit: Int?,
    ): TransitOutcome<List<io.allbus.core.model.StopSummary>> =
        requireStatic().map { it.nearby(center, limit) }

    override suspend fun routeRealtime(
        routeId: io.allbus.core.model.RouteId,
        directionId: io.allbus.core.model.DirectionId,
    ): TransitOutcome<io.allbus.core.model.RouteRealtime> =
        requireStatic().flatMap { idx ->
            // RT 401 → Auth、钩子异常 → Parse(错误在引擎调用期间产生,故调用后采样);其余保持引擎的 Network(30s)
            val result = engine(idx).routeRealtime(routeId, directionId)
            if (result is TransitOutcome.Err) {
                when (val rtErr = rt.lastErrorOf(RtNeed.VEHICLES)) {
                    is TransitError.Auth -> return TransitOutcome.Err(TransitError.Auth(message = "实时数据认证失败"))
                    is TransitError.Parse -> return TransitOutcome.Err(TransitError.Parse(rtErr.message ?: "钩子脚本异常"))
                    else -> {}
                }
            }
            result
        }

    override suspend fun stopArrivals(
        stopId: io.allbus.core.model.StopId,
        routeId: io.allbus.core.model.RouteId?,
        limit: Int?,
    ): TransitOutcome<io.allbus.core.model.StopArrivals> =
        requireStatic().flatMap { engine(it).stopArrivals(stopId, routeId, limit) }

    override suspend fun notices(cursor: Int, pageSize: Int): TransitOutcome<io.allbus.core.model.Page<io.allbus.core.model.Notice>> {
        guard()?.let { return TransitOutcome.Err(it) }
        val idx = static.index()
            ?: return TransitOutcome.Ok(io.allbus.core.model.Page(emptyList(), null)) // 公告不依赖静态
        return engine(idx).notices(cursor, pageSize)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            static.close()
        }
    }
}

/** 静态包生命周期:下载(进度)→ 摄入 → 快照落盘 → Ready;条件重验;失败惰性单飞重试。 */
internal class GtfsStaticStore(
    private val spec: GtfsSpec,
    private val auth: GtfsBackendFactory.AuthValues,
    private val fetcher: GtfsFeedFetcher,
    private val dir: File,
    private val scope: CoroutineScope,
    private val clock: Clock,
) {
    private val _preparation = MutableStateFlow<BackendPreparation?>(null)
    val preparation: StateFlow<BackendPreparation?> = _preparation

    private val indexRef = AtomicReference<GtfsStaticIndex?>(null)
    private var lastFailure: TransitError? = null
    private var job: Job? = null
    private val mutex = Mutex()

    private val zipFile get() = File(dir, "static.zip")
    private val snapshotFile get() = File(dir, "snapshot.bin")
    private val metaFile get() = File(dir, "meta.properties")

    suspend fun index(): GtfsStaticIndex? = indexRef.get()

    /** 同步读已就绪索引(覆盖上报用:只读 AtomicReference,不做 I/O、不触发准备)。 */
    fun indexOrNull(): GtfsStaticIndex? = indexRef.get()

    fun lastStaticError(): TransitError? = lastFailure

    fun ensureFresh() {
        if (job?.isActive == true) return
        if (indexRef.get() != null) return // 已就绪;新鲜度只在激活时机会式刷新(load 内)
        job = scope.launch { load() }
    }

    private suspend fun load() {
        mutex.withLock {
            try {
                loadInner()
            } catch (e: CancellationException) {
                throw e
            } catch (e: HookException) {
                lastFailure = TransitError.Parse("钩子脚本异常: ${e.message}")
                _preparation.value = BackendPreparation.Failed(lastFailure?.message ?: "钩子异常", retryable = false)
            } catch (e: Exception) {
                lastFailure = TransitError.Network(retryAfterMs = null, message = "静态数据下载失败: ${e.message}")
                _preparation.value = BackendPreparation.Failed(lastFailure?.message ?: "下载失败", retryable = true)
            }
        }
    }

    private suspend fun loadInner() {
        dir.mkdirs()
        // 1) 快照优先(内存映像,冷启动 <1s);损坏/版本不符 → 从缓存 zip 重摄入自愈
        if (snapshotFile.exists()) {
            try {
                val idx = GtfsStaticIndex.readFrom(java.io.DataInputStream(snapshotFile.inputStream().buffered()))
                indexRef.set(idx)
                lastFailure = null

                _preparation.value = BackendPreparation.Ready(statsOf(idx))
                maybeRevalidate()
                return
            } catch (ignored: Exception) {
                if (ignored is CancellationException) {
                    currentCoroutineContext().ensureActive()
                }
                runCatching { snapshotFile.delete() }
            }
        }
        // 2) 缓存 zip 复用(进程重启免重下)
        if (zipFile.exists()) {
            try {
                ingestFromDisk(readMeta().getProperty("etag", ""))
                maybeRevalidate()
                return
            } catch (ignored: Exception) {
                if (ignored is CancellationException) {
                    currentCoroutineContext().ensureActive()
                }
                runCatching { zipFile.delete() } // 坏缓存 → 全量重下
            }
        }
        // 3) 全量下载
        download()
    }

    /** 激活时机的静态新鲜度:zip 超过 cacheHours → 条件请求(304/失败回落缓存)。 */
    private suspend fun maybeRevalidate() {
        val meta = readMeta()
        val fetchedAt = meta.getProperty("fetchedAtMs", "0").toLong()
        val ageH = (clock.millis() - fetchedAt) / 3_600_000
        if (ageH < spec.cacheHours) return
        val oldStats = (_preparation.value as? BackendPreparation.Ready)?.stats
        _preparation.value = BackendPreparation.Refreshing(oldStats)
        val tmp = File(dir, "static.zip.tmp")
        val resp = runCatching {
            fetcher.fetchToFile(
                FeedRequest(
                    url = spec.staticUrl,
                    authHeader = authHeader(),
                    authQuery = authQuery(),
                    etag = meta.getProperty("etag", "").takeIf { it.isNotBlank() },
                    maxBytes = 200L * 1024 * 1024,
                ),
                tmp,
            )
        }.onFailure {
            if (it is CancellationException) {
                currentCoroutineContext().ensureActive()
            }
        }.getOrNull()
        when {
            resp == null -> {
                tmp.delete()
                _preparation.value = BackendPreparation.Ready(oldStats ?: "") // 回落缓存
            }
            resp.status == 304 -> {
                tmp.delete()
                writeMeta(meta.getProperty("etag", ""), clock.millis())
                _preparation.value = BackendPreparation.Ready(oldStats ?: "")
            }
            resp.status == 401 || resp.status == 403 -> {
                tmp.delete()
                lastFailure = TransitError.Auth(message = "静态数据认证失败")
                _preparation.value = BackendPreparation.Failed("认证失败", retryable = false)
            }
            resp.status != 200 -> {
                tmp.delete()
                _preparation.value = BackendPreparation.Ready(oldStats ?: "") // 失败保留旧索引
            }
            else -> {
                promoteTemp(tmp)
                _preparation.value = BackendPreparation.Parsing("解析静态包")
                ingestAndSnapshot(resp.etag)
            }
        }
    }

    private suspend fun download() {
        _preparation.value = BackendPreparation.Downloading(0, null)
        dir.mkdirs()
        val tmp = File(dir, "static.zip.tmp")
        val resp = try {
            fetcher.fetchToFile(
                FeedRequest(
                    url = spec.staticUrl,
                    authHeader = authHeader(),
                    authQuery = authQuery(),
                    maxBytes = 200L * 1024 * 1024,
                ),
                tmp,
                onProgress = { soFar, total ->
                    _preparation.value = BackendPreparation.Downloading(soFar, total)
                },
            )
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        when {
            resp.status == 401 || resp.status == 403 -> {
                tmp.delete()
                lastFailure = TransitError.Auth(message = "静态数据认证失败")
                _preparation.value = BackendPreparation.Failed("认证失败", retryable = false)
            }
            resp.status != 200 -> {
                tmp.delete()
                lastFailure = TransitError.Network(retryAfterMs = null, message = "静态数据下载失败: HTTP ${resp.status}")
                _preparation.value = BackendPreparation.Failed("HTTP ${resp.status}", retryable = true)
            }
            else -> {
                promoteTemp(tmp)
                _preparation.value = BackendPreparation.Parsing("解析静态包")
                ingestAndSnapshot(resp.etag)
            }
        }
    }

    /** 临时 zip → 原子改名(同分区 rename 失败时先删旧再试一次)。 */
    private fun promoteTemp(tmp: File) {
        if (!tmp.renameTo(zipFile)) {
            zipFile.delete()
            tmp.renameTo(zipFile)
        }
    }

    /** 已有缓存 zip(进程重启/快照损坏):直接摄入。 */
    private suspend fun ingestFromDisk(etag: String) {
        _preparation.value = BackendPreparation.Parsing("解析静态包")
        ingestAndSnapshot(etag)
    }

    private suspend fun ingestAndSnapshot(etag: String?) {
        val parsed = try {
            val zip = java.util.zip.ZipFile(zipFile)
            try {
                io.allbus.core.gtfs.ingest.GtfsIngestor().ingest(zip, includeRouteTypes = spec.includeRouteTypes)
            } finally {
                zip.close()
            }
        } catch (e: Exception) {
            if (e is CancellationException) {
                currentCoroutineContext().ensureActive()
            }
            // zip 结构损坏(摄入器内部 schema 错误已归一 Parse;此处归一 IO/压缩层)
            lastFailure = TransitError.Parse("静态包不可解析: ${e.message}")
            _preparation.value = BackendPreparation.Failed(lastFailure?.message ?: "数据不可用", retryable = false)
            return
        }
        val idx = when (parsed) {
            is TransitOutcome.Ok -> parsed.value
            is TransitOutcome.Err -> {
                lastFailure = parsed.error
                _preparation.value = BackendPreparation.Failed(parsed.error.message ?: "数据不可用", retryable = false)
                return
            }
        }
        indexRef.set(idx)
        lastFailure = null
        runCatching {
            val tmp = File(dir, "snapshot.bin.tmp")
            idx.writeTo(tmp)
            tmp.renameTo(snapshotFile)
            writeMeta(etag ?: "", clock.millis())
        }
        _preparation.value = BackendPreparation.Ready(statsOf(idx))
    }

    private fun statsOf(idx: GtfsStaticIndex): String =
        "${idx.feedInfo.routeCount} 线路 · ${idx.feedInfo.stopCount} 站" +
            (idx.feedInfo.feedVersion?.let { " · $it" } ?: "")

    private fun authHeader(): Pair<String, String>? =
        spec.staticAuth?.takeIf { it.location == GtfsSpec.AuthSpec.Location.HEADER }
            ?.let { it.name to (auth.secret(it.settingKey) ?: return null) }

    private fun authQuery(): Pair<String, String>? =
        spec.staticAuth?.takeIf { it.location == GtfsSpec.AuthSpec.Location.QUERY }
            ?.let { it.name to (auth.secret(it.settingKey) ?: return null) }

    private fun readMeta(): Properties = Properties().apply {
        if (metaFile.exists()) runCatching { metaFile.inputStream().use { load(it) } }
    }

    private fun writeMeta(etag: String, fetchedAtMs: Long) {
        Properties().apply {
            setProperty("etag", etag)
            setProperty("fetchedAtMs", fetchedAtMs.toString())
            metaFile.outputStream().use { store(it, null) }
        }
    }

    fun close() {
        job?.cancel()
        indexRef.set(null)
    }
}

/** RT 生命周期:按 PollKey 需求取 feed(L8)、10s 去抖单飞、单 feed 失败隔离、stale 判定。 */
internal class GtfsRealtimeStore(
    private val spec: GtfsSpec,
    private val auth: GtfsBackendFactory.AuthValues,
    private val fetcher: GtfsFeedFetcher,
    private val clock: Clock,
    private val minIntervalMs: Long = 10_000,
    private var staleAfterMs: Long = 90_000,
) {
    init {
        // §8:staleAfter = max(3×pollHint, 90s)
        staleAfterMs = maxOf(3L * (spec.pollHints[io.allbus.core.model.Capability.ROUTE_REALTIME] ?: 15) * 1000, 90_000)
    }

    private class FeedState(val url: String, val authSpec: GtfsSpec.AuthSpec?) {
        @Volatile
        var lastOkMs = 0L

        @Volatile
        var lastAttemptMs = 0L

        @Volatile
        var data: RtFeed? = null

        @Volatile
        var etag: String? = null

        @Volatile
        var lastError: TransitError? = null

        /** 取数中标记:锁外 I/O 期间防止同一 feed 重复拉取。 */
        @Volatile
        var inFlight = false
    }

    private val states: List<FeedState> = spec.feeds.map { f ->
        val a = f.auth
        FeedState(f.url, a)
    }
    private val mutexes = states.associate { it.url to Mutex() }

    private class SnapshotCache(val signature: List<Any?>, val value: GtfsRtSnapshot)

    /** 按需求组合缓存合并快照:feed 引用未变时直接复用,避免每个查询复制全量实体。 */
    private val snapshotCache = ConcurrentHashMap<Set<RtNeed>, SnapshotCache>()

    suspend fun snapshot(needs: Set<RtNeed>): GtfsRtSnapshot? {
        val relevant = states.filter { s -> relevant(s, needs) }
        if (relevant.isEmpty()) return null
        val nowMs = clock.millis()
        for (s in relevant) {
            val m = mutexes.getValue(s.url)
            // 锁只保护「是否到期」的判定与标记;网络 + 解码在锁外,
            // 并发查询读到旧快照即可,不再排队等 I/O。
            val due = m.withLock {
                if (!s.inFlight && nowMs - s.lastAttemptMs >= minIntervalMs) {
                    s.lastAttemptMs = nowMs
                    s.inFlight = true
                    true
                } else {
                    false
                }
            }
            if (due) {
                try {
                    fetchInto(s, nowMs)
                } finally {
                    s.inFlight = false
                }
            }
        }
        var stale = false
        var fetchedAt = 0L
        for (s in relevant) {
            val d = s.data
            if (d == null || nowMs - s.lastOkMs > staleAfterMs) {
                stale = true
                continue
            }
            fetchedAt = maxOf(fetchedAt, s.lastOkMs)
        }
        val signature = ArrayList<Any?>(relevant.size * 2 + 2)
        for (s in relevant) {
            signature.add(s.data)
            signature.add(s.lastOkMs)
        }
        signature.add(stale)
        signature.add(fetchedAt)
        snapshotCache[needs]?.takeIf { it.signature == signature }?.let { return it.value }

        val vehicles = ArrayList<io.allbus.core.gtfs.rt.RtVehicle>()
        val tripUpdates = ArrayList<io.allbus.core.gtfs.rt.RtTripUpdate>()
        val alerts = ArrayList<io.allbus.core.gtfs.rt.RtAlert>()
        for (s in relevant) {
            val d = s.data ?: continue
            if (nowMs - s.lastOkMs > staleAfterMs) continue
            vehicles += d.vehicles
            tripUpdates += d.tripUpdates
            alerts += d.alerts
        }
        val snapshot = GtfsRtSnapshot(vehicles, tripUpdates, alerts, fetchedAt, stale)
        snapshotCache[needs] = SnapshotCache(signature, snapshot)
        return snapshot
    }

    /** 该 feed 是否与需求相关(kind ALL 恒相关;VP→VEHICLES、TU→TRIP_UPDATES、Alerts→ALERTS)。 */
    private fun relevant(state: FeedState, needs: Set<RtNeed>): Boolean {
        val declared = spec.feeds.first { it.url == state.url }.kind
        return when (declared) {
            GtfsFeedKind.ALL -> needs.isNotEmpty()
            GtfsFeedKind.VEHICLE_POSITIONS -> RtNeed.VEHICLES in needs
            GtfsFeedKind.TRIP_UPDATES -> RtNeed.TRIP_UPDATES in needs
            GtfsFeedKind.ALERTS -> RtNeed.ALERTS in needs
        }
    }

    private suspend fun fetchInto(s: FeedState, nowMs: Long) {
        try {
            val declared = spec.feeds.first { it.url == s.url }
            val auth = declared.auth
            val resp = fetcher.fetch(
                FeedRequest(
                    url = s.url,
                    authHeader = auth?.takeIf { it.location == GtfsSpec.AuthSpec.Location.HEADER }
                        ?.let { it.name to (authValue(it) ?: return) },
                    authQuery = auth?.takeIf { it.location == GtfsSpec.AuthSpec.Location.QUERY }
                        ?.let { it.name to (authValue(it) ?: return) },
                    etag = s.etag,
                    timeoutMs = 10_000,
                ),
            )
            s.lastAttemptMs = nowMs
            if (resp.status == 304) {
                s.lastOkMs = clock.millis()
                s.lastError = null
                return
            }
            if (resp.status == 401 || resp.status == 403) {
                s.lastError = TransitError.Auth(message = "实时数据认证失败")
                return
            }
            if (resp.status != 200) {
                s.lastError = TransitError.Network(retryAfterMs = null, message = "HTTP ${resp.status}")
                return
            }
            val decoded = GtfsRtDecoder.decode(resp.bytes)
            when (decoded) {
                is TransitOutcome.Ok -> {
                    s.data = decoded.value
                    s.lastOkMs = clock.millis()
                    s.etag = resp.etag
                    s.lastError = null
                }
                is TransitOutcome.Err -> s.lastError = decoded.error
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HookException) {
            s.lastError = TransitError.Parse("钩子脚本异常: ${e.message}")
            s.lastAttemptMs = nowMs
        } catch (e: Exception) {
            s.lastError = TransitError.Network(retryAfterMs = null, message = "传输失败: ${e.message}")
            s.lastAttemptMs = nowMs
        }
    }

    private fun authValue(a: GtfsSpec.AuthSpec): String? = auth.secret(a.settingKey)

    fun health(): List<FeedHealth> = states.map {
        FeedHealth(
            url = KtorFeedFetcher.maskUrl(it.url),
            lastOkAtMs = it.lastOkMs,
            lastError = it.lastError,
        )
    }

    fun lastErrorOf(need: RtNeed): TransitError? =
        states.filter { relevant(it, setOf(need)) }.firstNotNullOfOrNull { it.lastError }

    data class FeedHealth(val url: String, val lastOkAtMs: Long, val lastError: TransitError?)
}
