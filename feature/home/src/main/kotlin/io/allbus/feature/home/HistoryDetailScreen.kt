package io.allbus.feature.home

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.RouteRowRef
import io.allbus.core.data.StopRowRef
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.data.historyRowKey
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private val emptyHistoryRowFlow = flowOf<HomeRow?>(null)

/**
 * 浏览历史详情:线路+站点混排分页(与主页历史面板同源),行 = 主页预览同一 [RouteListItem],
 * 共享 key [historyRowKey] 让行与 panel 标题在导航中 morph。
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
            emptyText = emptyText,
            key = { it.id },
            contentType = { it.kind.raw },
        ) { entry ->
            val refId = entry.refId ?: return@pagedRows
            val rowFlow = remember(entry) { viewModel.observeRow(entry) } ?: emptyHistoryRowFlow
            val row by rowFlow.collectAsStateWithLifecycle(initialValue = null)
            HomeRowListItem(
                row = row,
                sharedKey = historyRowKey(entry.kind, refId),
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                onClickRoute = { onNavigateRoute(refId, entry.name) },
                onClickStop = { onNavigateStop(refId) },
                onClickClock = { alertTarget = it },
            )
        }
    }
    AlertConfigSheet(target = alertTarget, onDismiss = { alertTarget = null }, onConfirm = onSaveAlertRule)
}

/** 浏览历史分页源:线路+站点混排,DAO LIMIT/OFFSET 取页(ts 降序)。 */
class HistoryDetailDataSource(
    private val history: HistoryRepository,
) : PagingSource<Int, HistoryEntry>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, HistoryEntry> =
        try {
            val page = params.key ?: 0
            val entries = history.browsePage(params.loadSize, page * params.loadSize)
            LoadResult.Page(
                data = entries,
                prevKey = if (page == 0) null else page - 1,
                nextKey = if (entries.size < params.loadSize) null else page + 1,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }

    override fun getRefreshKey(state: PagingState<Int, HistoryEntry>): Int? =
        state.anchorPosition?.let { anchor -> (anchor / PAGE_SIZE).coerceAtLeast(0) }

    private companion object {
        const val PAGE_SIZE = 5
    }
}

class HistoryDetailViewModel(
    private val history: HistoryRepository,
    private val rows: TransitRowRepository,
) : ViewModel() {

    /**
     * 浏览历史分页(线路+站点混排,与主页预览同 ts 顺序)。
     * 必须是 VM 属性:collectAsLazyPagingItems 以 Flow 实例为 remember key,
     * 每次组合新建 Pager/Flow 会重置分页并重新加载。
     */
    val data: Flow<PagingData<HistoryEntry>> =
        Pager(PagingConfig(pageSize = 5, initialLoadSize = 5, enablePlaceholders = false)) {
            HistoryDetailDataSource(history)
        }.flow

    /** 行级数据:线路(参照站/方向)或站点;无 refId 的条目(QUERY)不渲染行。 */
    fun observeRow(entry: HistoryEntry): Flow<HomeRow>? {
        val refId = entry.refId ?: return null
        val key = historyRowKey(entry.kind, refId)
        return when (entry.kind) {
            HistoryKind.ROUTE -> rows.routeRow(
                RouteRowRef(
                    key = key,
                    routeId = RouteId(refId),
                    routeName = entry.name,
                    refStopId = entry.refStopId,
                    refDirectionId = entry.refDirectionId,
                ),
            ).map { HomeRow.Route(it) }

            HistoryKind.STOP -> rows.stopRow(StopRowRef(key, StopId(refId), entry.name))
                .map { HomeRow.Stop(it) }

            HistoryKind.QUERY -> null
        }
    }
}
