package io.allbus.core.model

/**
 * 统一错误模式(docs/architecture.md §3)。
 * [retryable] 由 PollEngine 消费:可重试 → 指数退避/[TransitError.retryAfterMs] 尊重;不可重试 → 暂停轮询等待手动刷新。
 */
sealed interface TransitError {
    val message: String?
    val retryAfterMs: Long?

    /** 可重试性:Network / Backend 可重试,其余视为终态,由宿主暂停轮询。 */
    val retryable: Boolean
        get() = this is Network || this is Backend

    /** 凭据被拒/会话失效(自愈一次后仍失败)。 */
    data class Auth(override val message: String? = null) : TransitError {
        override val retryAfterMs: Long? = null
    }

    /** 传输失败/超时/限流;[retryAfterMs] 尊重上游 Retry-After。 */
    data class Network(
        override val retryAfterMs: Long? = null,
        override val message: String? = null,
    ) : TransitError

    /** 上游响应形状/schema 违例(确定性问题,重试无益)。 */
    data class Parse(override val message: String? = null) : TransitError {
        override val retryAfterMs: Long? = null
    }

    /** 「已收班/不存在」级终态空(与 Ok(空列表) 的「此刻暂无」区分,见 docs/architecture.md §3)。 */
    data object Empty : TransitError {
        override val message: String? = null
        override val retryAfterMs: Long? = null
    }

    /** 能力缺失(协商被拒或 manifest 未声明)。 */
    data class Unsupported(
        val capability: Capability,
        override val message: String? = null,
    ) : TransitError {
        override val retryAfterMs: Long? = null
    }

    /** 插件自定义错误码,可重试。 */
    data class Backend(
        val code: String,
        override val retryAfterMs: Long? = null,
        override val message: String? = null,
    ) : TransitError
}
