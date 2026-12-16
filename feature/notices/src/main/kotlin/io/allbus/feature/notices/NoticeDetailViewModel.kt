package io.allbus.feature.notices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.NoticeReadRepository
import io.allbus.core.model.Notice
import io.allbus.core.model.Realtime
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 公告详情屏状态：加载中 / 加载失败可重试 / 找不到公告 / 正文内容。 */
sealed interface NoticeDetailUiState {
    data object Loading : NoticeDetailUiState

    data class Error(val error: TransitError) : NoticeDetailUiState

    data object NotFound : NoticeDetailUiState

    data class Content(
        val notice: Notice,
        val isRead: Boolean,
        /** 受影响站点解析结果（stopId → 站点名）；未解析/失败时界面回退 stopId 原值。 */
        val stopNames: Map<StopId, String> = emptyMap(),
    ) : NoticeDetailUiState
}

/**
 * 公告详情 ViewModel（工单 10）。
 *
 * **数据获取**：路由只带 `noticeId`，先查 [NoticeCache]（列表页/上次详情加载写入）；
 * 未命中则通过 `TransitClient.notices(cursor, pageSize)` 逐页查找，命中即停，
 * `nextCursor == null` 判为不存在，单次最多翻 [MAX_PAGES] 页（防上游游标异常/过深翻页），
 * 任一页失败进入 [NoticeDetailUiState.Error] 由界面重试（从第一页重新查）。
 *
 * **已读**：找到公告后调用 `NoticeReadRepository.markRead(id)`（列表页点击已先标记，此处幂等，
 * 保证直接进入详情也「打开即已读」）；界面状态持续观察 `readIds()` 流。
 *
 * **受影响站点名**：先尝试 `stationDetail(stopId)`（后端声明 STATION_DETAIL 时）；
 * 未声明/失败则回退 `observeStopArrivals(stopId)` 取 `StopArrivals.stop.name` 的首个非 Loading 结果；
 * 都失败则不改写（界面显示 stopId 原值）。解析在独立协程异步补齐，不阻塞正文先渲染。
 */
@Suppress("TooManyFunctions") // 查找分页、重试、已读与站点名解析各自独立可测
class NoticeDetailViewModel(
    private val transit: TransitClient,
    private val readRepository: NoticeReadRepository,
    val noticeId: String,
    private val cache: NoticeCache = NoticeCache(),
) : ViewModel() {

    private sealed interface LoadResult {
        data object Loading : LoadResult

        data class Error(val error: TransitError) : LoadResult

        data object NotFound : LoadResult

        data class Found(val notice: Notice) : LoadResult
    }

    private sealed interface FindResult {
        data class Found(val notice: Notice) : FindResult

        data object NotFound : FindResult

        data class Error(val error: TransitError) : FindResult
    }

    private val loadResult = MutableStateFlow<LoadResult>(LoadResult.Loading)
    private val stopNames = MutableStateFlow<Map<StopId, String>>(emptyMap())

    private val readIds: StateFlow<Set<String>> = readRepository.readIds()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val state: StateFlow<NoticeDetailUiState> = combine(loadResult, readIds, stopNames) { load, reads, names ->
        when (load) {
            LoadResult.Loading -> NoticeDetailUiState.Loading
            is LoadResult.Error -> NoticeDetailUiState.Error(load.error)
            LoadResult.NotFound -> NoticeDetailUiState.NotFound
            is LoadResult.Found -> NoticeDetailUiState.Content(
                notice = load.notice,
                isRead = load.notice.id in reads,
                stopNames = names,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, NoticeDetailUiState.Loading)

    private var loadJob: Job? = null
    private var stopNamesJob: Job? = null

    init {
        load()
    }

    /** 加载失败后的重试（重新从第一页查找）。 */
    fun retry() {
        load()
    }

    private fun load() {
        loadJob?.cancel()
        stopNamesJob?.cancel()
        loadJob = viewModelScope.launch {
            loadResult.value = LoadResult.Loading
            stopNames.value = emptyMap()
            val cached = cache.get(noticeId)
            if (cached != null) {
                onFound(cached)
                return@launch
            }
            when (val found = findNotice()) {
                is FindResult.Found -> onFound(found.notice)
                is FindResult.Error -> loadResult.value = LoadResult.Error(found.error)
                FindResult.NotFound -> loadResult.value = LoadResult.NotFound
            }
        }
    }

    private suspend fun findNotice(): FindResult {
        var cursor = 0
        var pages = 0
        val visited = mutableSetOf<Int>()
        while (pages < MAX_PAGES) {
            if (!visited.add(cursor)) return FindResult.NotFound
            val page = when (val outcome = transit.notices(cursor = cursor, pageSize = PAGE_SIZE)) {
                is TransitOutcome.Ok -> outcome.value
                is TransitOutcome.Err -> return FindResult.Error(outcome.error)
            }
            page.items.firstOrNull { notice -> notice.id == noticeId }?.let { return FindResult.Found(it) }
            cursor = page.nextCursor ?: return FindResult.NotFound
            pages++
        }
        return FindResult.NotFound
    }

    private fun onFound(notice: Notice) {
        cache.put(listOf(notice))
        loadResult.value = LoadResult.Found(notice)
        viewModelScope.launch { readRepository.markRead(notice.id) }
        resolveStopNames(notice)
    }

    private fun resolveStopNames(notice: Notice) {
        val ids = affectedStopIds(notice)
        stopNamesJob?.cancel()
        if (ids.isEmpty()) return
        stopNamesJob = viewModelScope.launch {
            coroutineScope {
                ids.forEach { stopId ->
                    launch {
                        val name = resolveStopName(stopId)
                        if (!name.isNullOrBlank()) {
                            stopNames.update { current -> current + (stopId to name) }
                        }
                    }
                }
            }
        }
    }

    /** 单站名解析：stationDetail 优先 → 首个非 Loading 的到站数据 → null（界面降级 stopId）。 */
    private suspend fun resolveStopName(stopId: StopId): String? {
        val station = runCatching { transit.stationDetail(stopId) }.getOrElse { error ->
            if (error is CancellationException) throw error
            null
        }
        if (station is TransitOutcome.Ok) {
            station.value.station.name.takeIf { it.isNotBlank() }?.let { return it }
        }
        val arrivals = runCatching {
            withTimeoutOrNull(STOP_NAME_TIMEOUT_MS) {
                transit.observeStopArrivals(stopId)
                    .filter { realtime -> realtime !is Realtime.Loading }
                    .firstOrNull()
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            null
        }
        return (arrivals as? Realtime.Ready)?.data?.stop?.name?.takeIf { it.isNotBlank() }
    }

    companion object {
        /** 单页大小与公告列表分页源一致。 */
        internal const val PAGE_SIZE = NoticePagingSource.PAGE_SIZE

        /** 查找上限：50 页 = 1000 条，超过视为不存在（避免病态游标无限翻页）。 */
        internal const val MAX_PAGES = 50

        /** 到站回退解析站名的等待上限，超时静默降级 stopId。 */
        internal const val STOP_NAME_TIMEOUT_MS = 5_000L
    }
}
