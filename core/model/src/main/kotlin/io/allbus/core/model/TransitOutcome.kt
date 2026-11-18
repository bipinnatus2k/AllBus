package io.allbus.core.model

/**
 * 一次快照取数的结果。错误是值不是异常:贯穿 data → UI,不 throw 穿层。
 */
sealed interface TransitOutcome<out T> {
    data class Ok<T>(val value: T) : TransitOutcome<T>
    data class Err(val error: TransitError) : TransitOutcome<Nothing>

    fun getOrNull(): T? = (this as? Ok)?.value
    fun errorOrNull(): TransitError? = (this as? Err)?.error
}

inline fun <T, R> TransitOutcome<T>.fold(onOk: (T) -> R, onErr: (TransitError) -> R): R = when (this) {
    is TransitOutcome.Ok -> onOk(value)
    is TransitOutcome.Err -> onErr(error)
}

inline fun <T, R> TransitOutcome<T>.map(f: (T) -> R): TransitOutcome<R> = fold(
    onOk = { TransitOutcome.Ok(f(it)) },
    onErr = { TransitOutcome.Err(it) },
)

inline fun <T, R> TransitOutcome<T>.flatMap(f: (T) -> TransitOutcome<R>): TransitOutcome<R> = fold(
    onOk = { f(it) },
    onErr = { TransitOutcome.Err(it) },
)

/** 顺带处理错误并保留原值(副作用观察点)。 */
inline fun <T> TransitOutcome<T>.onErr(block: (TransitError) -> Unit): TransitOutcome<T> {
    if (this is TransitOutcome.Err) block(error)
    return this
}
