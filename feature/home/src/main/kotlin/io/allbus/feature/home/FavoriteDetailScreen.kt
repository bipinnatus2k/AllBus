package io.allbus.feature.home

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.data.favoriteRowKey
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * 收藏详情:静态「全部收藏」头(协议无 provider/city 字段,不做伪筛选)+ 分页行。
 * 分页未就绪前先渲染主页预览种子(同 key 同布局,过渡首帧无位移);
 * 行静态信息与主页同源,实时尾槽独立刷新;主页同款行 + 16dp 内边距(与标题一致)。
 */
@Composable
fun FavoriteDetailScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
    onSaveAlertRule: suspend (StopId, RouteId, Int) -> Unit,
    onNavigateUp: () -> Unit,
    viewModel: FavoriteDetailViewModel,
    modifier: Modifier = Modifier,
) {
    val pagingItems = viewModel.data.collectAsLazyPagingItems()
    val refreshStarted = rememberPagingRefreshStarted(pagingItems)
    var alertTarget by remember { mutableStateOf<AlertTarget?>(null) }
    val emptyText = stringResource(HomePanel.FAVORITES.emptyRes)
    HomeDetailScaffold(
        panel = HomePanel.FAVORITES,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    ) {
        stickyHeader(key = "favorite-all") {
            Text(
                text = stringResource(R.string.home_favorite_all),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("favorite/all"),
            )
        }
        pagedRows(
            items = pagingItems,
            seed = viewModel.seedFavorites,
            refreshStarted = refreshStarted,
            emptyText = emptyText,
            key = { favoriteRowKey(it.type, it.refId) },
            contentType = { it.type.raw },
        ) { entry ->
            // 静态首帧由条目信息打底;realtimeFlow 不在列表作用域收集(槽内收集,刷新只重组徽标)
            val rowState = remember(entry) { viewModel.observeRowStatic(entry) }
                .collectAsStateWithLifecycle(initialValue = entry.staticRow())
            HomeRowListItem(
                row = rowState.value,
                realtimeFlow = remember(entry) { viewModel.observeRowRealtime(entry) },
                showClockButton = true,
                modifier = Modifier.padding(horizontal = 16.dp),
                onClickRoute = { onNavigateRoute(entry.refId, entry.name) },
                onClickStop = { onNavigateStop(entry.refId) },
                onClickClock = { alertTarget = it },
            )
        }
    }
    AlertConfigSheet(target = alertTarget, onDismiss = { alertTarget = null }, onConfirm = onSaveAlertRule)
}

/**
 * 收藏分页源:全量收藏(ts 降序)内存切片;PAGE_SIZE 与三详情屏对齐。
 * key = 行偏移(非页号):Paging 首载 initialLoadSize = 3×pageSize 而 append 用 pageSize,
 * 页号 × loadSize 会在 append 时重载已载区间 → LazyColumn 重复 key 崩溃(真实事故)。
 */
class FavoriteDetailDataSource(
    private val favorites: FavoriteRepository,
) : PagingSource<Int, FavoriteEntry>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, FavoriteEntry> =
        try {
            val from = params.key ?: 0
            val all = favorites.allFavorites().first()
            val entries = all.drop(from).take(params.loadSize)
            val next = from + entries.size
            LoadResult.Page(
                data = entries,
                prevKey = (from - params.loadSize).takeIf { it >= 0 },
                nextKey = if (next >= all.size) null else next,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }

    /** 刷新锚点向下取整到页界:与 append/prepend 的 pageSize 分块对齐,prepend 不重叠。 */
    override fun getRefreshKey(state: PagingState<Int, FavoriteEntry>): Int? =
        state.anchorPosition?.let { anchor -> (anchor / PAGE_SIZE) * PAGE_SIZE }

    private companion object {
        const val PAGE_SIZE = DETAIL_PAGE_SIZE
    }
}

class FavoriteDetailViewModel(
    favorites: FavoriteRepository,
    private val rows: TransitRowRepository,
    preview: HomePanelPreview,
) : ViewModel() {

    /** 过渡种子:主页预览快照(VM 构造时定型)。 */
    val seedFavorites: List<FavoriteEntry> = preview.favorites

    /**
     * 收藏分页(线路+站点,ts 降序)。
     * 必须是 VM 属性:collectAsLazyPagingItems 以 Flow 实例为 remember key,
     * 每次组合新建 Pager/Flow 会重置分页并重新加载。
     */
    val data: Flow<PagingData<FavoriteEntry>> =
        Pager(PagingConfig(pageSize = DETAIL_PAGE_SIZE, enablePlaceholders = false)) {
            FavoriteDetailDataSource(favorites)
        }.flow

    /** 行静态流:线路(收藏时记录的参照站/方向)或站点。 */
    fun observeRowStatic(entry: FavoriteEntry): Flow<HomeRow> = rows.favoriteRowStatic(entry)

    /** 行实时流:参照站到站或首条到站。 */
    fun observeRowRealtime(entry: FavoriteEntry): Flow<RowRealtime> = rows.favoriteRowRealtime(entry)
}
