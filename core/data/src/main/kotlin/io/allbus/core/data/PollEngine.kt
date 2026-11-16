package io.allbus.core.data

import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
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
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select

/** 轮询键:Realtime 状态与刷新信号的标识。 */
sealed interface PollKey {
    val id: String

    data class Arrivals(val stopId: StopId, val routeId: RouteId? = null) : PollKey {
        override val id: String = "arrivals:${stopId.raw}:${routeId?.raw ?: "-"}"
    }

    data class Realtime(val routeId: RouteId, val directionId: DirectionId) : PollKey {
        override val id: String = "realtime:${routeId.raw}:${directionId.raw}"
    }

    /** 按能力生成轮询键(data 层内部用于通知等一次性能力占位)。 */
    data class Op(val capability: Capability) : PollKey {
        override val id: String = "op:${capability.wireName}"
    }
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
 * - 收集停止 → 轮询停止(冷流)。
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class PollEngine(private val clock: Clock) {

    private val signals = ConcurrentHashMap<String, MutableSharedFlow<Unit>>()

    /** 请求立即刷新某键;信号 conflated,至多积压一次。 */
    fun refresh(key: PollKey) {
        signalFor(key.id).tryEmit(Unit)
    }

    fun <T> observe(
        policy: RefreshPolicy,
        key: PollKey,
        fetch: suspend () -> TransitOutcome<T>,
    ): Flow<Realtime<T>> = flow {
        coroutineScope {
            val events: ReceiveChannel<Unit> = signalFor(key.id).conflate().produceIn(this)
            // 丢弃收集前遗留的旧信号
            events.tryReceive()
            var last: T? = null
            var lastAt = 0L
            var retries = 0

            while (currentCoroutineContext().isActive) {
                if (last == null) emit(Realtime.Loading)
                var waitMs = policy.intervalMs

                when (val outcome = fetch()) {
                    is TransitOutcome.Ok -> {
                        last = outcome.value
                        lastAt = clock.millis()
                        retries = 0
                        emit(Realtime.Ready(outcome.value, lastAt))
                        waitMs = policy.intervalMs + jitter(policy)
                    }
                    is TransitOutcome.Err -> {
                        val error = outcome.error
                        if (error is TransitError.Empty) emit(Realtime.Empty)
                        else emit(Realtime.Error(error, last))
                        waitMs = when {
                            !error.retryable -> PAUSE_UNTIL_REFRESH
                            else -> {
                                retries++
                                error.retryAfterMs ?: policy.backoffFor(retries - 1)
                            }
                        }
                    }
                }

                val signalled = select {
                    events.onReceive { true }
                    onTimeout(waitMs) { false }
                }
                if (signalled && last != null) {
                    // Ready 期手动刷新:以旧数据打底进入刷新态,随后立即重拉
                    emit(Realtime.Ready(last!!, lastAt, refreshing = true))
                }
            }
        }
    }

    private fun signalFor(id: String): MutableSharedFlow<Unit> = signals.getOrPut(id) {
        MutableSharedFlow(replay = 0, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }

    private fun jitter(policy: RefreshPolicy): Long =
        if (policy.jitterMs <= 0) 0 else Random.nextLong(0, policy.jitterMs + 1)

    private companion object {
        /** 不可重试错误的挂起时长:等待手动 refresh 信号唤醒。 */
        const val PAUSE_UNTIL_REFRESH = Long.MAX_VALUE / 4
    }
}
