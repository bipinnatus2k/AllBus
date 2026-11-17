package io.allbus.core.model

/**
 * 轮询策略(默认供 UI 屏使用;到站提醒的自适应节流传入专属策略)。
 * 全部时间由宿主 PollEngine 拥有,后端与插件无定时器。
 */
data class RefreshPolicy(
    /** 成功后的稳定轮询间隔。 */
    val intervalMs: Long = 15_000,
    /** 首次失败后的退避起点。 */
    val initialBackoffMs: Long = 30_000,
    /** 退避上限。 */
    val maxBackoffMs: Long = 300_000,
    /** 单次请求超时(注入 host.http 与原生客户端)。 */
    val timeoutMs: Long = 10_000,
    /** 间隔抖动上限,避免多消费者同步尖峰。 */
    val jitterMs: Long = 1_500,
) {
    init {
        require(intervalMs > 0 && initialBackoffMs > 0 && maxBackoffMs >= initialBackoffMs && timeoutMs > 0 && jitterMs >= 0) {
            "RefreshPolicy 的参数不合法"
        }
    }

    fun backoffFor(retryCount: Int): Long {
        // shift 30 已远超 maxBackoffMs 的量级;先饱和乘法,避免 Long 溢出成负数
        val multiplier = 1L shl retryCount.coerceIn(0, 30)
        val saturated = if (initialBackoffMs > Long.MAX_VALUE / multiplier) {
            Long.MAX_VALUE
        } else {
            initialBackoffMs * multiplier
        }
        return saturated.coerceAtMost(maxBackoffMs)
    }
}
