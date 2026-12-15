package io.allbus.core.alerting

import io.allbus.core.model.Realtime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

/**
 * 取第一条可判定的实时状态:跳过首帧 [Realtime.Loading]。
 * Empty/Error 同样是终态,由调用方按「本轮无数据」降级,不要在这里吞掉。
 */
internal suspend fun <T> Flow<Realtime<T>>.firstSettled(): Realtime<T> =
    filter { it !is Realtime.Loading }.first()
