package io.allbus.core.designsystem.semantic

import io.allbus.core.model.TransitError

/** 错误 → 用户可读的语义分类(Composable 层映射为资源文案)。 */
enum class ErrorCategory { AUTH, NETWORK, PARSE, EMPTY, UNSUPPORTED, BACKEND }

data class ErrorBannerSpec(
    val category: ErrorCategory,
    /** 是否建议用户重试(与 TransitError.retryable 一致)。 */
    val retryable: Boolean,
)

/** TransitError → 横幅规格。纯函数。 */
fun errorBannerSpec(error: TransitError): ErrorBannerSpec = ErrorBannerSpec(
    category = when (error) {
        is TransitError.Auth -> ErrorCategory.AUTH
        is TransitError.Network -> ErrorCategory.NETWORK
        is TransitError.Parse -> ErrorCategory.PARSE
        TransitError.Empty -> ErrorCategory.EMPTY
        is TransitError.Unsupported -> ErrorCategory.UNSUPPORTED
        is TransitError.Backend -> ErrorCategory.BACKEND
    },
    retryable = error.retryable,
)
