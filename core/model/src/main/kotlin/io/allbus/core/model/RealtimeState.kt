package io.allbus.core.model

/**
 * 实时数据的生命周期状态(只由 PollEngine/RealtimeOrchestrator 产生,docs/architecture.md §7)。
 *
 * - [Loading]:首拉在途,无可显示数据。
 * - [Ready]:有数据;[Ready.refreshing] 表示正在以旧数据打底刷新(下拉/手动刷新)。
 * - [Empty]:权威空(「已收班」)。
 * - [Error]:本次取数失败;[Error.last] 保留最近一次 Ready 数据供 UI 横幅。
 */
sealed interface Realtime<out T> {
    data object Loading : Realtime<Nothing>

    data class Ready<T>(
        val data: T,
        /** 数据时间戳(ms),驱动「N 秒前更新」标注。 */
        val fetchedAtMs: Long,
        val refreshing: Boolean = false,
    ) : Realtime<T>

    data object Empty : Realtime<Nothing>

    data class Error<T>(
        val error: TransitError,
        val last: T? = null,
    ) : Realtime<T>
}

/** 可直接渲染的数据:Ready 取 data,Error 取 last,其余 null。 */
val <T> Realtime<T>.dataOrNull: T?
    get() = when (this) {
        is Realtime.Ready -> data
        is Realtime.Error -> last
        else -> null
    }
