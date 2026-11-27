package io.allbus.core.data

import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 轮询键:Realtime 状态与刷新信号的标识。
 * 直接用 data class 相等性做键——不接受字符串拼接(不透明 id 含分隔符时会碰撞)。
 *
 * [site] 是必须参与身份的一段(docs/multi-backend.md §9.2):两个后端/两座城市的同名
 * stopId、routeId 会撞键,导致 A 的行显示 B 的实时数据——这是最难排查的一类串流。
 */
sealed interface PollKey {
    val site: SiteId

    data class Arrivals(
        override val site: SiteId,
        val stopId: StopId,
        val routeId: RouteId? = null,
    ) : PollKey

    data class Realtime(
        override val site: SiteId,
        val routeId: RouteId,
        val directionId: DirectionId,
    ) : PollKey

    /** 按能力生成轮询键(data 层内部用于通知等一次性能力占位)。 */
    data class Op(override val site: SiteId, val capability: Capability) : PollKey
}

/**
 * 宿主轮询引擎(docs/architecture.md §7)——时间的主人。
 *
 * 语义(虚拟时间可测,详见 PollEngineSpec):
 * - 收集即立即首拉(无可显示数据时先发 [Realtime.Loading]);
 * - 成功 → [Realtime.Ready](fetchedAt=now) → 间隔(+抖动)下一拉;
 * - 可重试失败 → [Realtime.Error](error, last=最近 Ready 数据) → retryAfterMs ?: 指数退避;
 * - 不可重试失败 → 发一次终态后**暂停**,等待 refresh 信号;
 * - refresh(key)(conflated):Ready 期收到 → 立即重拉并以 Ready(旧, refreshing=true) 过渡;
 *   取数中收到 → 完成后立即再拉一次(不并发堆积);
 * - Err(Empty) → [Realtime.Empty]「已收班」;Ok(空列表) → Ready(空列表)「此刻暂无」;
 * - 收集停止 → 轮询停止(冷流);
 * - 取数并发受 [maxConcurrentFetches] 闸门限制(弱网下多行同取不齐射);排队只推迟该键本次取数及其后的间隔起点,不放大并发。
 *
 * [workDispatcher] 非空时整条轮询(取数 + 后端解码)经 `flowOn` 移出收集者线程 —— 生产装配
 * 传 `Dispatchers.Default`,UI 收集者(Main)只收到最终快照;测试默认 null 保持内联执行,
 * 虚拟时间(advanceTimeBy)仍可驱动轮询。
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class PollEngine(
    private val clock: Clock,
    private val maxConcurrentFetches: Int = DEFAULT_MAX_CONCURRENT_FETCHES,
    private val workDispatcher: CoroutineDispatcher? = null,
) {
    init {
        require(maxConcurrentFetches > 0) { "maxConcurrentFetches 必须 > 0" }
    }

    private class Signal(val flow: MutableSharedFlow<Unit>) {
        val refs = AtomicInteger(0)
    }

    private val signals = ConcurrentHashMap<PollKey, Signal>()
    private val fetchGate = Semaphore(maxConcurrentFetches)

    /** 请求立即刷新某键;信号 conflated,至多积压一次。无订阅者时直接丢弃。 */
    fun refresh(key: PollKey) {
        signals[key]?.flow?.tryEmit(Unit)
    }

    fun <T> observe(
        policy: RefreshPolicy,
        key: PollKey,
        fetch: suspend () -> TransitOutcome<T>,
    ): Flow<Realtime<T>> = flow {
        coroutineScope {
            val signal = acquireSignal(key)
            try {
                val events: ReceiveChannel<Unit> = signal.flow.conflate().produceIn(this)
                // 丢弃收集前遗留的旧信号
                events.tryReceive()
                var last: T? = null
                var lastAt = 0L
                var retries = 0

                while (currentCoroutineContext().isActive) {
                    if (last == null) emit(Realtime.Loading)
                    var waitMs = policy.intervalMs

                    when (val outcome = fetchSafely(fetch)) {
                        is TransitOutcome.Ok -> {
                            last = outcome.value
                            lastAt = clock.millis()
                            retries = 0
                            emit(Realtime.Ready(outcome.value, lastAt))
                            waitMs = policy.intervalMs + jitter(policy)
                        }
                        is TransitOutcome.Err -> {
                            val error = outcome.error
                            if (error is TransitError.Empty) {
                                // 「已收班」是终态快照:清掉旧数据,避免下次刷新/错误把收班前数据复活
                                last = null
                                lastAt = 0L
                                emit(Realtime.Empty)
                            } else {
                                emit(Realtime.Error(error, last))
                            }
                            waitMs = when {
                                !error.retryable -> PAUSE_UNTIL_REFRESH
                                else -> {
                                    retries++
                                    // 负值/0 会让 onTimeout 立刻触发形成热循环;下限 1 秒
                                    error.retryAfterMs?.coerceAtLeast(1_000L)
                                        ?: policy.backoffFor(retries - 1)
                                }
                            }
                        }
                    }

                    val signalled = select {
                        events.onReceive { true }
                        onTimeout(waitMs) { false }
                    }
                    if (signalled) {
                        // 手动刷新:立即取数并重置退避(docs §7)
                        retries = 0
                        if (last != null) {
                            emit(Realtime.Ready(last, lastAt, refreshing = true))
                        }
                    }
                }
            } finally {
                releaseSignal(key, signal)
            }
        }
    }.let { source -> if (workDispatcher == null) source else source.flowOn(workDispatcher) }

    private suspend fun <T> fetchSafely(fetch: suspend () -> TransitOutcome<T>): TransitOutcome<T> =
        try {
            fetchGate.withPermit { fetch() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // 后端/适配器缺陷不得终止整条轮询流;视为可重试的内部错误
            TransitOutcome.Err(TransitError.Backend("engine_exception", message = e.message))
        }

    private companion object {
        /** 不可重试错误的挂起时长:等待手动 refresh 信号唤醒。 */
        const val PAUSE_UNTIL_REFRESH = Long.MAX_VALUE / 4

        /** 默认取数并发:常规 1-2 屏行宽裕,弱网下多行同取不齐射。 */
        const val DEFAULT_MAX_CONCURRENT_FETCHES = 4
    }

    // acquire/release 都用 ConcurrentHashMap.compute:引用计数与增删在同一原子操作内,
// 新订阅者不会 attach 到刚被移除的 Signal 上而永久丢失 refresh 信号。
    private fun acquireSignal(key: PollKey): Signal = signals.compute(key) { _, existing ->
        val signal = existing ?: Signal(
            MutableSharedFlow(replay = 0, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST),
        )
        signal.refs.incrementAndGet()
        signal
    }!!

    private fun releaseSignal(key: PollKey, signal: Signal) {
        signals.compute(key) { _, existing ->
            when {
                existing !== signal -> existing
                signal.refs.decrementAndGet() == 0 -> null
                else -> existing
            }
        }
    }

    private fun jitter(policy: RefreshPolicy): Long =
        if (policy.jitterMs <= 0) 0 else Random.nextLong(0, policy.jitterMs + 1)
}
