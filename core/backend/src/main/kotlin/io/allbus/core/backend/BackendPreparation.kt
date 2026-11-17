package io.allbus.core.backend

/**
 * 后端运行时准备状态(下载/解析/就绪/刷新/失败)。
 * 仅原生协议族(如 allbus.gtfs 的静态包摄入)使用;null = 就绪或不适用。
 * 由后端经 [PreparationReporter] 提供,协商透传到 [BackendState.Active.preparation],设置页渲染进度卡片。
 */
sealed interface BackendPreparation {
    data class Downloading(val bytesSoFar: Long, val bytesTotal: Long?) : BackendPreparation
    data class Parsing(val phase: String) : BackendPreparation
    data class Ready(val stats: String) : BackendPreparation
    data class Refreshing(val oldStats: String?) : BackendPreparation
    data class Failed(val reason: String, val retryable: Boolean) : BackendPreparation
}

/** 准备态能力接口:后端可选实现,Registry 协商时透传(与 Streaming 能力接口同一惯例)。 */
interface PreparationReporter {
    fun preparation(): BackendPreparation?
}
