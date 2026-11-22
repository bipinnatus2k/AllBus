package io.allbus.feature.home

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import androidx.paging.PagingState
import androidx.paging.compose.collectAsLazyPagingItems
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

private val emptyHistoryRowFlow = flowOf<HomeRow?>(null)

/**
 * 浏览历史详情:线路+站点混排分页(与主页历史面板同源)。
 * 分页未就绪前先渲染主页预览种子(同 key 同布局,过渡首帧无位移);
 * 行 = 主页预览同一渲染,QUERY(无 refId)条目不渲染行。
 */
@Composable
fun HistoryDetailScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
    onSaveAlertRule: suspend (StopId, RouteId, Int) -> Unit,
    onNavigateUp: () -> Unit,
    viewModel: HistoryDetailViewModel,
    modifier: Modifier = Modifier,
) {
    val pagingItems = viewModel.data.collectAsLazyPagingItems()
    val refreshStarted = rememberPagingRefreshStarted(pagingItems)
    var alertTarget by remember { mutableStateOf<AlertTarget?>(null) }
    val emptyText = stringResource(HomePanel.HISTORY.emptyRes)
    HomeDetailScaffold(
        panel = HomePanel.HISTORY,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    ) {
        pagedRows(
            items = pagingItems,
            seed = viewModel.seedHistory,
            refreshStarted = refreshStarted,
            emptyText = emptyText,
            key = { it.id },
            contentType = { it.kind.raw },
        ) { entry ->
            val refId = entry.refId ?: return@pagedRows
            // 静态首帧由条目信息打底(QUERY 无 refId 已在上方跳过);realtimeFlow 槽内收集
            val staticFlow = remember(entry) { viewModel.observeRowStatic(entry) } ?: emptyHistoryRowFlow
            val rowState = staticFlow.collectAsStateWithLifecycle(initialValue = entry.staticRow())
            HomeRowListItem(
                row = rowState.value,
                realtimeFlow = remember(entry) { viewModel.observeRowRealtime(entry) } ?: flowOf(RowRealtime.Loading),
                showClockButton = true,
                modifier = Modifier.padding(horizontal = 16.dp),
                onClickRoute = { onNavigateRoute(refId, entry.name) },
                onClickStop = { onNavigateStop(refId) },
                onClickClock = { alertTarget = it },
            )
        }
    }
    AlertConfigSheet(target = alertTarget, onDismiss = { alertTarget = null }, onConfirm = onSaveAlertRule)
}

/**
 * 浏览历史分页源:线路+站点混排,DAO LIMIT/OFFSET 取页(ts 降序)。
 * key = 行偏移(非页号):Paging 首载 initialLoadSize = 3×pageSize 而 append 用 pageSize,
 * 页号 × loadSize 会在 append 时重载已载区间 → LazyColumn 重复 key 崩溃(真实事故)。
 */
class HistoryDetailDataSource(
    private val history: HistoryRepository,
) : PagingSource<Int, HistoryEntry>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, HistoryEntry> =
        try {
            val from = params.key ?: 0
            val entries = history.browsePage(params.loadSize, from)
            LoadResult.Page(
                data = entries,
                prevKey = (from - params.loadSize).takeIf { it >= 0 },
                nextKey = if (entries.size < params.loadSize) null else from + entries.size,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }

    /** 刷新锚点向下取整到页界:与 append/prepend 的 pageSize 分块对齐,prepend 不重叠。 */
    override fun getRefreshKey(state: PagingState<Int, HistoryEntry>): Int? =
        state.anchorPosition?.let { anchor -> (anchor / PAGE_SIZE) * PAGE_SIZE }

    private companion object {
        const val PAGE_SIZE = DETAIL_PAGE_SIZE
    }
}

class HistoryDetailViewModel(
    history: HistoryRepository,
    private val rows: TransitRowRepository,
    preview: HomePanelPreview,
) : ViewModel() {

    /** 过渡种子:主页预览快照(VM 构造时定型)。 */
    val seedHistory: List<HistoryEntry> = preview.history

    /**
     * 浏览历史分页(线路+站点混排,与主页预览同 ts 顺序)。
     * 必须是 VM 属性:collectAsLazyPagingItems 以 Flow 实例为 remember key,
     * 每次组合新建 Pager/Flow 会重置分页并重新加载。
     */
    val data: Flow<PagingData<HistoryEntry>> =
        Pager(PagingConfig(pageSize = DETAIL_PAGE_SIZE, enablePlaceholders = false)) {
            HistoryDetailDataSource(history)
        }.flow

    /** 行静态流(QUERY 无行):线路(参照站/方向)或站点。 */
    fun observeRowStatic(entry: HistoryEntry): Flow<HomeRow>? = rows.historyRowStatic(entry)

    /** 行实时流(QUERY 无行):参照站到站或首条到站。 */
    fun observeRowRealtime(entry: HistoryEntry): Flow<RowRealtime>? = rows.historyRowRealtime(entry)
}
