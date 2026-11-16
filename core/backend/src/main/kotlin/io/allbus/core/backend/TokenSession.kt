package io.allbus.core.backend

import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 原生后端可复用的自愈式会话深模块(docs/architecture.md §4)。
 *
 * 语义:有效 token 直用;无 token/失效(token 已过 validUntilMs)→ 互斥重取一次(并发单飞)→
 * 重试 block 一次;block 再次返回 Auth → 上抛 Auth(**不循环自愈**)。
 * 插件侧等价模式见 docs/plugin-authoring.md §6.3(模块级 token + 401 重登一次)。
 */
class TokenSession(
    private val clock: Clock,
    private val acquire: suspend () -> TransitOutcome<TokenState>,
) {
    data class TokenState(
        val token: String,
        /** 绝对过期时刻(ms);null = 不过期(由 Auth 信号驱动失效)。 */
        val validUntilMs: Long? = null,
    )

    private val mutex = Mutex()
    private var current: TokenState? = null

    suspend fun <T> withToken(block: suspend (String) -> TransitOutcome<T>): TransitOutcome<T> {
        var retry = false
        while (true) {
            val token = current?.takeIf { !expired(it) } ?: refresh().getOrNull()
            if (token == null) {
                // 刷新失败:上抛刷新错误(通常是 Auth/Network)
                return refreshFailure ?: TransitOutcome.Err(TransitError.Auth("无法获取 token"))
            }
            return when (val result = block(token.token)) {
                is TransitOutcome.Ok -> result
                is TransitOutcome.Err -> {
                    if (result.error is TransitError.Auth && !retry) {
                        retry = true
                        invalidate()
                        continue // 自愈一次
                    }
                    result
                }
            }
        }
    }

    private suspend fun refresh(): TransitOutcome<TokenState> = mutex.withLock {
        // 双检:并发的另一个调用可能已完成刷新
        current?.takeIf { !expired(it) }?.let { return TransitOutcome.Ok(it) }
        when (val fresh = acquire()) {
            is TransitOutcome.Ok -> {
                current = fresh.value
                refreshFailure = null
                fresh
            }
            is TransitOutcome.Err -> {
                refreshFailure = fresh
                fresh
            }
        }
    }

    private fun expired(state: TokenState): Boolean =
        state.validUntilMs != null && clock.millis() >= state.validUntilMs

    private fun invalidate() {
        current = null
    }

    private var refreshFailure: TransitOutcome.Err? = null
}
