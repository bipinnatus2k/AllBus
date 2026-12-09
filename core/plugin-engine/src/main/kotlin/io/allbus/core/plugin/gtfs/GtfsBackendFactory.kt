package io.allbus.core.plugin.gtfs

import io.allbus.core.backend.AbstractBackend
import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendPreparation
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CoverageReporter
import io.allbus.core.backend.CoverageSource
import io.allbus.core.backend.NativeBackendFactory
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PreparationReporter
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.RequestHook
import io.allbus.core.backend.TransitBackend
import io.allbus.core.gtfs.dataset.FeedHookException
import io.allbus.core.gtfs.dataset.FeedRequest
import io.allbus.core.gtfs.dataset.FeedResponse
import io.allbus.core.gtfs.dataset.GtfsFeedFetcher
import io.allbus.core.gtfs.dataset.GtfsStaticPlan
import io.allbus.core.gtfs.dataset.GtfsStaticStatus
import io.allbus.core.gtfs.index.GtfsStaticIndex
import io.allbus.core.gtfs.query.GtfsQueryEngine
import io.allbus.core.gtfs.query.GtfsRtSnapshot
import io.allbus.core.gtfs.query.RtNeed
import io.allbus.core.gtfs.rt.GtfsRtDecoder
import io.allbus.core.gtfs.rt.RtFeed
import io.allbus.core.model.FareQuery
import io.allbus.core.model.FareQuote
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.flatMap
import io.allbus.core.model.map
import java.io.File
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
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
 *
 * 静态数据集的生命周期归 :core:gtfs 的 [GtfsStaticDataset](工单 11);本工厂只做
 * 协议族校验、声明块映射(spec → plan)与后端装配。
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
            initialManifest = refined,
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

internal class GtfsBackend(
    initialManifest: BackendManifest,
    private val spec: GtfsSpec,
    auth: GtfsBackendFactory.AuthValues,
    fetcher: GtfsFeedFetcher,
    dataDir: File,
    scope: CoroutineScope,
    private val clock: Clock,
    private val hook: RequestHook?,
) : AbstractBackend(initialManifest), PreparationReporter, CoverageReporter, AutoCloseable {

    private val hooked = HookedFetcher(fetcher, hook)
    private val static = gtfsStaticDatasetOf(spec, auth, hooked, dataDir, scope, clock)
    private val rt = GtfsRealtimeStore(spec, auth, hooked, clock)
    private val closed = AtomicBoolean(false)
    private val scope = scope
    private var capabilitiesJob: Job? = null

    /** 摄入完成后才能诚实派生票价/频率能力(manifest 在创建时看不到 zip 内容)。 */
    @Volatile
    override var manifest: BackendManifest = initialManifest
        private set

    private val rtSource = io.allbus.core.gtfs.query.RtSource { needs -> rt.snapshot(needs) }

    /** 引擎按就绪索引构建(廉价:仅持引用;时间归宿主 clock)。 */
    private fun engine(idx: GtfsStaticIndex) = GtfsQueryEngine(idx, rtSource, clock)

    fun start() {
        static.ensureFresh()
        // 状态机异步到 Ready:一旦索引可用就把动态能力并入 manifest(TransitClient 的能力门据此放行)
        capabilitiesJob = scope.launch {
            static.status.first { it is GtfsStaticStatus.Ready }
            static.indexOrNull()?.let(::applyDerivedCapabilities)
        }
    }

    /** 静态包内容决定的能力:票价表 / frequencies.txt;都没有 → 不声明(旧 feed 逐位不变)。 */
    private fun applyDerivedCapabilities(idx: GtfsStaticIndex) {
        val derived = GtfsSpec.fareCapabilities(idx.fareTables) +
            GtfsSpec.frequencyCapabilities(idx.hasFrequencies)
        if (derived.isEmpty()) return
        val merged = manifest.capabilities + derived
        if (merged == manifest.capabilities) return
        // manifest 即协商(docs/architecture.md §4):派生能力并入也要重过一次协商
        // (manifest ∩ 宿主支持集),Active 才写回可见 manifest;注册表每次 states() 都重协商,视图自然收敛。
        val renegotiated = Negotiation.negotiate(manifest.copy(capabilities = merged))
        if (renegotiated is BackendState.Active) manifest = renegotiated.manifest
    }

    override fun preparation(): BackendPreparation? = static.status.value?.toPreparation()

    private fun GtfsStaticStatus.toPreparation(): BackendPreparation = when (this) {
        is GtfsStaticStatus.Downloading -> BackendPreparation.Downloading(bytesSoFar, bytesTotal)
        is GtfsStaticStatus.Parsing -> BackendPreparation.Parsing(message)
        is GtfsStaticStatus.Refreshing -> BackendPreparation.Refreshing(oldStats)
        is GtfsStaticStatus.Ready -> BackendPreparation.Ready(stats)
        is GtfsStaticStatus.Failed -> BackendPreparation.Failed(message, retryable)
    }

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
        val idx = static.indexOrNull()
        if (idx != null) {
            applyDerivedCapabilities(idx) // 兜底:状态回调未跑到的场景(如快照直读)
            return TransitOutcome.Ok(idx)
        }
        return TransitOutcome.Err(static.lastError() ?: TransitError.Network(retryAfterMs = 2_000, message = "静态数据准备中"))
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

    /** 站点层级/站台/站内路径:未知站点 → Empty(与 routeDetail 同语义)。 */
    override suspend fun stationDetail(stopId: io.allbus.core.model.StopId): TransitOutcome<io.allbus.core.model.StationInfo> =
        requireStatic().flatMap { idx ->
            idx.stationDetail(stopId)?.let { TransitOutcome.Ok(it) } ?: TransitOutcome.Err(TransitError.Empty)
        }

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

    override suspend fun fareQuote(query: FareQuery): TransitOutcome<FareQuote> =
        requireStatic().flatMap { engine(it).fareQuote(query) }

    /**
     * 公告只依赖 RT alerts 快照,不依赖静态索引(工单 11 核对项 5):此前静态未就绪时
     * 被拦截成空页,界面显示「没有公告」——现在走真实数据,未就绪时的错误由 RT 层报。
     */
    override suspend fun notices(cursor: Int, pageSize: Int): TransitOutcome<io.allbus.core.model.Page<io.allbus.core.model.Notice>> {
        guard()?.let { return TransitOutcome.Err(it) }
        return GtfsQueryEngine.noticesFrom(rtSource.snapshot(setOf(RtNeed.ALERTS)), clock, cursor, pageSize)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            capabilitiesJob?.cancel()
            static.close()
        }
    }
}

/** spec → 静态数据集声明 + SECRET 解析(工厂侧胶水)。 */
private fun gtfsStaticDatasetOf(
    spec: GtfsSpec,
    auth: GtfsBackendFactory.AuthValues,
    fetcher: GtfsFeedFetcher,
    dataDir: File,
    scope: CoroutineScope,
    clock: Clock,
): io.allbus.core.gtfs.dataset.GtfsStaticDataset =
    io.allbus.core.gtfs.dataset.GtfsStaticDataset(
        plan = GtfsStaticPlan(
            staticUrl = spec.staticUrl,
            cacheHours = spec.cacheHours,
            includeRouteTypes = spec.includeRouteTypes,
            auth = spec.staticAuth?.let {
                GtfsStaticPlan.AuthPlan(
                    location = when (it.location) {
                        GtfsSpec.AuthSpec.Location.HEADER -> GtfsStaticPlan.AuthPlan.Location.HEADER
                        GtfsSpec.AuthSpec.Location.QUERY -> GtfsStaticPlan.AuthPlan.Location.QUERY
                    },
                    name = it.name,
                    settingKey = it.settingKey,
                )
            },
        ),
        secrets = { key -> auth.secret(key) },
        fetcher = fetcher,
        dir = dataDir,
        scope = scope,
        clock = clock,
    )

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
        val tripModifications = ArrayList<io.allbus.core.gtfs.rt.RtTripModifications>()
        // TripModifications 可能随任一实时 feed 下发;只在需要 RT 实体(VP/TU)时收集,
        // 纯公告分页(needs=ALERTS)不做无谓复制。
        val includeTripModifications = RtNeed.VEHICLES in needs || RtNeed.TRIP_UPDATES in needs
        for (s in relevant) {
            val d = s.data ?: continue
            if (nowMs - s.lastOkMs > staleAfterMs) continue
            vehicles += d.vehicles
            tripUpdates += d.tripUpdates
            alerts += d.alerts
            if (includeTripModifications) tripModifications += d.tripModifications
        }
        val snapshot = GtfsRtSnapshot(vehicles, tripUpdates, alerts, fetchedAt, stale, tripModifications)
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
            // 密钥缺失 → 显式 Auth(工单 11 核对项 4);不再静默裸请求
            val header = auth?.takeIf { it.location == GtfsSpec.AuthSpec.Location.HEADER }?.let {
                val secret = authValue(it) ?: run {
                    s.lastError = TransitError.Auth(message = "实时数据鉴权密钥未配置: ${it.settingKey}")
                    s.lastAttemptMs = nowMs
                    return
                }
                it.name to secret
            }
            val query = auth?.takeIf { it.location == GtfsSpec.AuthSpec.Location.QUERY }?.let {
                val secret = authValue(it) ?: run {
                    s.lastError = TransitError.Auth(message = "实时数据鉴权密钥未配置: ${it.settingKey}")
                    s.lastAttemptMs = nowMs
                    return
                }
                it.name to secret
            }
            val resp = fetcher.fetch(
                FeedRequest(
                    url = s.url,
                    authHeader = header,
                    authQuery = query,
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
        } catch (e: FeedHookException) {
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
