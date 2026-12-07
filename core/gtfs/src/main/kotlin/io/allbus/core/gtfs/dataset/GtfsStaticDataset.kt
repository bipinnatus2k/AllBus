package io.allbus.core.gtfs.dataset

import io.allbus.core.model.TransitError
import java.io.File
import java.time.Clock
import java.util.Properties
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

/**
 * 静态数据集生命周期状态(本模块自有类型;:core:plugin-engine 的工厂映射为
 * BackendPreparation 呈现给注册表,避免让解析核心依赖 SPI 层)。
 */
sealed interface GtfsStaticStatus {
    data class Downloading(val bytesSoFar: Long, val bytesTotal: Long?) : GtfsStaticStatus

    data class Parsing(val message: String) : GtfsStaticStatus

    data class Refreshing(val oldStats: String?) : GtfsStaticStatus

    data class Ready(val stats: String) : GtfsStaticStatus

    data class Failed(val message: String, val retryable: Boolean) : GtfsStaticStatus
}

/** 静态包声明(由 :core:plugin-engine 的 GtfsSpec 校验后映射;本模块不认识 manifest)。 */
data class GtfsStaticPlan(
    val staticUrl: String,
    /** zip 超过该小时数 → 条件请求重验(304/失败回落缓存)。 */
    val cacheHours: Long,
    val includeRouteTypes: Set<Int>,
    /** 静态包鉴权声明;缺失密钥 → Auth 错误(不再静默裸请求)。 */
    val auth: AuthPlan?,
) {
    data class AuthPlan(val location: Location, val name: String, val settingKey: String) {
        enum class Location { HEADER, QUERY }
    }
}

/**
 * GTFS 静态数据集的生命周期唯一归属(工单 11):读快照 → 复用缓存 zip → 全量下载 →
 * 摄入 → 快照落盘;条件重验;失败惰性单飞重试。抓取经可替换的 [GtfsFeedFetcher]
 * (生产网络实现,测试假实现 + 虚拟时间,可测「中途取消」)。
 *
 * 生命周期一致性裁定(工单 11 核对项的修复):
 * - 读快照失败 → 只删快照(自愈);重验中的失败(如写元数据磁盘满)**不动**已加载快照;
 * - 摄入失败 → 连缓存 zip 一起淘汰(坏包不再每次重新摄入一遍);
 * - 下载体积超限 → 不可重试(docs §8.1「无重试」);
 * - 鉴权密钥缺失 → 显式 Auth 错误,不再静默裸请求。
 */
class GtfsStaticDataset(
    private val plan: GtfsStaticPlan,
    private val secrets: (String) -> String?,
    private val fetcher: GtfsFeedFetcher,
    private val dir: File,
    private val scope: CoroutineScope,
    private val clock: Clock,
) {
    private val _status = MutableStateFlow<GtfsStaticStatus?>(null)
    val status: StateFlow<GtfsStaticStatus?> = _status

    private val indexRef = AtomicReference<io.allbus.core.gtfs.index.GtfsStaticIndex?>(null)
    private var lastFailure: TransitError? = null
    private var job: Job? = null
    private val mutex = Mutex()

    private val zipFile get() = File(dir, "static.zip")
    private val snapshotFile get() = File(dir, "snapshot.bin")
    private val metaFile get() = File(dir, "meta.properties")

    /** 同步读已就绪索引(覆盖上报用:只读 AtomicReference,不做 I/O、不触发准备)。 */
    fun indexOrNull(): io.allbus.core.gtfs.index.GtfsStaticIndex? = indexRef.get()

    fun lastError(): TransitError? = lastFailure

    fun ensureFresh() {
        if (job?.isActive == true) return
        if (indexRef.get() != null) return // 已就绪;新鲜度只在激活时机会式刷新(load 内)
        job = scope.launch { load() }
    }

    fun close() {
        job?.cancel()
        indexRef.set(null)
    }

    private suspend fun load() {
        mutex.withLock {
            try {
                loadInner()
            } catch (e: CancellationException) {
                throw e
            } catch (e: FeedHookException) {
                lastFailure = TransitError.Parse("钩子脚本异常: ${e.message}")
                _status.value = GtfsStaticStatus.Failed(lastFailure?.message ?: "钩子异常", retryable = false)
            } catch (e: FeedTooLargeException) {
                lastFailure = TransitError.Parse(e.message ?: "下载体积超出上限")
                _status.value = GtfsStaticStatus.Failed(lastFailure?.message ?: "下载体积超出上限", retryable = false)
            } catch (e: Exception) {
                lastFailure = TransitError.Network(retryAfterMs = null, message = "静态数据下载失败: ${e.message}")
                _status.value = GtfsStaticStatus.Failed(lastFailure?.message ?: "下载失败", retryable = true)
            }
        }
    }

    private suspend fun loadInner() {
        dir.mkdirs()
        // 1) 快照优先(内存映像,冷启动 <1s);损坏 → 删快照,从缓存 zip 重摄入自愈。
        //    重验走 loadInner 之外:重验的失败(写元数据磁盘满等)不得删掉已加载的快照。
        var loaded = false
        if (snapshotFile.exists()) {
            try {
                val idx = io.allbus.core.gtfs.index.GtfsStaticIndex.readFrom(
                    java.io.DataInputStream(snapshotFile.inputStream().buffered()),
                )
                indexRef.set(idx)
                lastFailure = null
                _status.value = GtfsStaticStatus.Ready(statsOf(idx))
                loaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
                runCatching { snapshotFile.delete() }
            }
        }
        if (loaded) {
            maybeRevalidate()
            return
        }
        // 2) 缓存 zip 复用(进程重启免重下);摄入失败 → 连 zip 一起淘汰(坏包自愈 = 重下)
        if (zipFile.exists()) {
            try {
                _status.value = GtfsStaticStatus.Parsing("解析静态包")
                ingestAndSnapshot(readMeta().getProperty("etag", ""), evictOnFail = true)
                maybeRevalidate()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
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
        if (ageH < plan.cacheHours) return
        val oldStats = (_status.value as? GtfsStaticStatus.Ready)?.stats
        _status.value = GtfsStaticStatus.Refreshing(oldStats)
        val auth = resolveAuth()
        if (auth is AuthResolution.Missing) {
            lastFailure = TransitError.Auth(message = "静态数据鉴权密钥未配置: ${auth.key}")
            _status.value = GtfsStaticStatus.Failed(lastFailure?.message ?: "鉴权未配置", retryable = false)
            return
        }
        val tmp = File(dir, "static.zip.tmp")
        val resp = runCatching {
            fetcher.fetchToFile(
                FeedRequest(
                    url = plan.staticUrl,
                    authHeader = (auth as? AuthResolution.Ok)?.header,
                    authQuery = (auth as? AuthResolution.Ok)?.query,
                    etag = meta.getProperty("etag", "").takeIf { it.isNotBlank() },
                    maxBytes = MAX_BYTES,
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
                _status.value = GtfsStaticStatus.Ready(oldStats ?: "") // 回落缓存
            }
            resp.status == 304 -> {
                tmp.delete()
                writeMeta(meta.getProperty("etag", ""), clock.millis())
                _status.value = GtfsStaticStatus.Ready(oldStats ?: "")
            }
            else -> {
                val failure = checkFetchStatus(resp.status)
                if (failure != null) {
                    tmp.delete()
                    lastFailure = failure
                    _status.value = GtfsStaticStatus.Failed("认证失败", retryable = false)
                } else {
                    promoteTemp(tmp)
                    _status.value = GtfsStaticStatus.Parsing("解析静态包")
                    ingestAndSnapshot(resp.etag, evictOnFail = false)
                }
            }
        }
    }

    private suspend fun download() {
        _status.value = GtfsStaticStatus.Downloading(0, null)
        dir.mkdirs()
        val auth = resolveAuth()
        if (auth is AuthResolution.Missing) {
            // 显式 Auth(工单 11 核对项 4):不再静默裸请求,让调用方与设置页看到真原因
            lastFailure = TransitError.Auth(message = "静态数据鉴权密钥未配置: ${auth.key}")
            _status.value = GtfsStaticStatus.Failed(lastFailure?.message ?: "鉴权未配置", retryable = false)
            return
        }
        val tmp = File(dir, "static.zip.tmp")
        val resp = try {
            fetcher.fetchToFile(
                FeedRequest(
                    url = plan.staticUrl,
                    authHeader = (auth as? AuthResolution.Ok)?.header,
                    authQuery = (auth as? AuthResolution.Ok)?.query,
                    maxBytes = MAX_BYTES,
                ),
                tmp,
                onProgress = { soFar, total ->
                    _status.value = GtfsStaticStatus.Downloading(soFar, total)
                },
            )
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        // 成功路径(200)与重验共用 acceptFetch;失败语义不同:下载失败=可重试,重验失败=回落缓存
        val failure = checkFetchStatus(resp.status)
        if (failure != null) {
            tmp.delete()
            lastFailure = failure
            _status.value = if (failure is TransitError.Auth) {
                GtfsStaticStatus.Failed("认证失败", retryable = false)
            } else {
                GtfsStaticStatus.Failed("HTTP ${resp.status}", retryable = true)
            }
            return
        }
        promoteTemp(tmp)
        _status.value = GtfsStaticStatus.Parsing("解析静态包")
        ingestAndSnapshot(resp.etag, evictOnFail = true)
    }

    /** 401/403 → Auth;非 200(且非 304,重验自行处理)→ Network。null = 可接受。 */
    private fun checkFetchStatus(status: Int): TransitError? = when {
        status == 401 || status == 403 -> TransitError.Auth(message = "静态数据认证失败")
        status != 200 && status != 304 -> TransitError.Network(retryAfterMs = null, message = "静态数据下载失败: HTTP $status")
        else -> null
    }

    /** 临时 zip → 原子改名(同分区 rename 失败时先删旧再试一次)。 */
    private fun promoteTemp(tmp: File) {
        if (!tmp.renameTo(zipFile)) {
            zipFile.delete()
            tmp.renameTo(zipFile)
        }
    }

    /**
     * 摄入 + 快照落盘。[evictOnFail]:失败时是否淘汰缓存 zip/快照。
     * 缓存复用与全量下载传 true(坏包自愈=重下);**重验传 false**——重验失败时
     * 内存索引与磁盘快照都是先前成功状态,删掉就是工单 11 核对项 1 的回归。
     */
    private suspend fun ingestAndSnapshot(etag: String?, evictOnFail: Boolean) {
        val parsed = try {
            val zip = java.util.zip.ZipFile(zipFile)
            try {
                io.allbus.core.gtfs.ingest.GtfsIngestor().ingest(zip, includeRouteTypes = plan.includeRouteTypes)
            } finally {
                zip.close()
            }
        } catch (e: Exception) {
            if (e is CancellationException) {
                currentCoroutineContext().ensureActive()
            }
            // zip 结构损坏(摄入器内部 schema 错误已归一 Parse;此处归一 IO/压缩层);
            // 淘汰坏包(工单 11 核对项 2),否则每次调用都重新摄入一遍
            lastFailure = TransitError.Parse("静态包不可解析: ${e.message}")
            _status.value = GtfsStaticStatus.Failed(lastFailure?.message ?: "数据不可用", retryable = false)
            if (evictOnFail) {
                runCatching { zipFile.delete() }
                runCatching { snapshotFile.delete() }
            }
            return
        }
        val idx = when (parsed) {
            is io.allbus.core.model.TransitOutcome.Ok -> parsed.value
            is io.allbus.core.model.TransitOutcome.Err -> {
                lastFailure = parsed.error
                _status.value = GtfsStaticStatus.Failed(parsed.error.message ?: "数据不可用", retryable = false)
                if (evictOnFail) {
                    runCatching { zipFile.delete() }
                    runCatching { snapshotFile.delete() }
                }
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
        _status.value = GtfsStaticStatus.Ready(statsOf(idx))
    }

    private fun statsOf(idx: io.allbus.core.gtfs.index.GtfsStaticIndex): String =
        "${idx.feedInfo.routeCount} 线路 · ${idx.feedInfo.stopCount} 站" +
            (idx.feedInfo.feedVersion?.let { " · $it" } ?: "")

    private sealed interface AuthResolution {
        data class Ok(val header: Pair<String, String>?, val query: Pair<String, String>?) : AuthResolution
        data class Missing(val key: String) : AuthResolution
    }

    private fun resolveAuth(): AuthResolution {
        val declared = plan.auth ?: return AuthResolution.Ok(null, null)
        val secret = secrets(declared.settingKey)
            ?: return AuthResolution.Missing(declared.settingKey)
        return when (declared.location) {
            GtfsStaticPlan.AuthPlan.Location.HEADER -> AuthResolution.Ok(declared.name to secret, null)
            GtfsStaticPlan.AuthPlan.Location.QUERY -> AuthResolution.Ok(null, declared.name to secret)
        }
    }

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

    companion object {
        /** 下载体积上限(docs/gtfs-native.md §8.1)。 */
        const val MAX_BYTES = 200L * 1024 * 1024
    }
}
