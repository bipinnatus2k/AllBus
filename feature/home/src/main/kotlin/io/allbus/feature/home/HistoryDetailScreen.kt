package io.allbus.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import androidx.paging.PagingState
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.SiteId
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.data.StopRowState
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import ui.feice.mochi.theme.MochiTheme

/**
 * 浏览历史详情:线路+站点混排分页(与主页历史面板同源)。
 * 分页未就绪前先渲染主页预览种子(同 key 同布局,首帧无跳变);
 * 行 = 主页预览同一渲染,QUERY(无 refId)条目不渲染行。
 */
@Composable
fun HistoryDetailScreen(
    onNavigateRoute: (String, String, SiteId?) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    onNavigateUp: () -> Unit,
    viewModel: HistoryDetailViewModel,
    modifier: Modifier = Modifier,
) {
    val pagingItems = viewModel.data.collectAsLazyPagingItems()
    val refreshStarted = rememberPagingRefreshStarted(pagingItems)
    val skeletonVisible = rememberPagedSkeletonVisible(pagingItems, viewModel.seedHistory, refreshStarted)
    var alertTarget by remember { mutableStateOf<AlertTarget?>(null) }
    val emptyText = stringResource(HomePanel.HISTORY.emptyRes)
    HomeDetailScaffold(
        panel = HomePanel.HISTORY,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    ) {
        pagedRows(
            items = pagingItems,
            seed = viewModel.seedHistory,
            refreshStarted = refreshStarted,
            skeletonVisible = skeletonVisible,
            emptyText = emptyText,
            key = { it.id },
            contentType = { it.kind.raw },
        ) { entry ->
            val refId = entry.refId ?: return@pagedRows
            // 静态首帧由条目信息打底(QUERY 无 refId 已在上方跳过);realtimeFlow 槽内收集
            val staticFlow = remember(entry) { viewModel.observeRowStatic(entry) } ?: return@pagedRows
            val initial = remember(entry) { entry.staticRow() } ?: return@pagedRows
            val rowState = staticFlow.collectAsStateWithLifecycle(initialValue = initial)
            HomeRowListItem(
                row = rowState.value,
                realtimeFlow = remember(entry) { viewModel.observeRowRealtime(entry) } ?: flowOf(RowRealtime.Loading),
                showClockButton = true,
                onClickRoute = { onNavigateRoute(refId, entry.name, entry.site) },
                onClickStop = { onNavigateStop(refId, entry.site) },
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

    /** 过渡种子:主页预览快照(VM 构造时定型);QUERY 无 refId 不可渲染,先剔除(否则会占空槽并抑制骨架)。 */
    val seedHistory: List<HistoryEntry> = preview.history.filter { it.refId != null }

    /**
     * 浏览历史分页(线路+站点混排,与主页预览同 ts 顺序)。
     * 必须是 VM 属性 + cachedIn:collectAsLazyPagingItems 以 Flow 实例为 remember key,
     * 每次组合新建 Pager/Flow 会重置分页;cachedIn 在 viewModelScope 共享同一上游
     * (重组/重新订阅不再触发重复加载,崩溃根因修复)。
     */
    val data: Flow<PagingData<HistoryEntry>> =
        Pager(PagingConfig(pageSize = DETAIL_PAGE_SIZE, enablePlaceholders = false)) {
            HistoryDetailDataSource(history)
        }.flow
            .cachedIn(viewModelScope)

    /** 行静态流(QUERY 无行):线路(参照站/方向)或站点。 */
    fun observeRowStatic(entry: HistoryEntry): Flow<HomeRow>? = rows.historyRowStatic(entry)

    /** 行实时流(QUERY 无行):参照站到站或首条到站。 */
    fun observeRowRealtime(entry: HistoryEntry): Flow<RowRealtime>? = rows.historyRowRealtime(entry)
}

// region Preview

/** 历史行程整屏:顶栏「历史行程」+ 线路/站点混排行(分页静态样本;浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HistoryDetailPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            val entries = remember { previewHistoryEntries() }
            HomeDetailScaffold(panel = HomePanel.HISTORY, onNavigateUp = {}) {
                items(entries, key = { it.id }) { entry ->
                    HomeRowListItem(
                        row = remember(entry) { previewHistoryRow(entry) },
                        realtimeFlow = remember(entry) { previewHistoryRealtime(entry) },
                        showClockButton = true,
                    )
                }
            }
        }
    }
}

private fun previewHistoryEntries(): List<HistoryEntry> = listOf(
    HistoryEntry(
        id = 1,
        kind = HistoryKind.ROUTE,
        refId = "B737",
        name = "B737 路",
        refStopId = StopId("s-B737"),
        browsedAt = 1_765_000_000_000L,
    ),
    HistoryEntry(
        id = 2,
        kind = HistoryKind.STOP,
        refId = "s1",
        name = "科技园②站",
        browsedAt = 1_764_900_000_000L,
    ),
    HistoryEntry(
        id = 3,
        kind = HistoryKind.ROUTE,
        refId = "M245",
        name = "M245 路",
        refStopId = StopId("s-M245"),
        browsedAt = 1_764_800_000_000L,
    ),
)

private fun previewHistoryRow(entry: HistoryEntry): HomeRow = when (entry.kind) {
    HistoryKind.STOP -> HomeRow.Stop(
        StopRowState(
            key = entry.rowKey(),
            stopId = StopId(entry.refId.orEmpty()),
            stopName = entry.name,
            loading = false,
            routes = listOf(
                StopArrivalRow(
                    routeId = RouteId("B737"),
                    routeName = "B737",
                    arrivals = listOf(Arrival(eta = Eta.In(3), stopsAway = 2)),
                ),
            ),
        ),
    )

    else -> {
        val (origin, destination) = when (entry.refId) {
            "B737" -> "科技园总站" to "世界之窗"
            else -> "高新园" to "深大地铁站"
        }
        HomeRow.Route(
            RouteRowState(
                key = entry.rowKey(),
                routeId = RouteId(entry.refId.orEmpty()),
                routeName = entry.name,
                refStopId = entry.refStopId,
                refStopName = origin,
                headsign = destination,
                stops = listOf(
                    StopOnRoute(StopId("s-${entry.refId}-0"), origin, 0),
                    StopOnRoute(StopId("s-${entry.refId}-1"), destination, 1),
                ),
                firstBus = LocalTime.of(6, 0),
                lastBus = LocalTime.of(22, 30),
            ),
        )
    }
}

private fun previewHistoryRealtime(entry: HistoryEntry): Flow<RowRealtime> = flowOf(
    if (entry.kind == HistoryKind.STOP) {
        RowRealtime.Ready(
            routeName = "B737",
            arrival = Arrival(eta = Eta.In(3), stopsAway = 2),
        )
    } else {
        RowRealtime.Ready(
            arrival = if (entry.refId == "B737") {
                Arrival(eta = Eta.In(3), stopsAway = 2)
            } else {
                Arrival(eta = Eta.In(12), stopsAway = 4)
            },
        )
    },
)

// endregion
