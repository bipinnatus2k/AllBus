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
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.RouteRowRef
import io.allbus.core.data.StopRowRef
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.data.favoriteRowKey
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 收藏详情:静态「全部收藏」头(协议无 provider/city 字段,不做伪筛选)+ 分页行。
 * 行与主页收藏预览同源同 key,导航过渡中同一个 ListItem 变形展开。
 */
@OptIn(ExperimentalFoundationApi::class)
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
            emptyText = emptyText,
            key = { favoriteRowKey(it.type, it.refId) },
            contentType = { it.type.raw },
        ) { entry ->
            val rowFlow = remember(entry) { viewModel.observeRow(entry) }
            val row by rowFlow.collectAsStateWithLifecycle(initialValue = null)
            HomeRowListItem(
                row = row,
                sharedKey = favoriteRowKey(entry.type, entry.refId),
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                onClickRoute = { onNavigateRoute(entry.refId, entry.name) },
                onClickStop = { onNavigateStop(entry.refId) },
                onClickClock = { alertTarget = it },
            )
        }
    }
    AlertConfigSheet(target = alertTarget, onDismiss = { alertTarget = null }, onConfirm = onSaveAlertRule)
}

/** 收藏分页源:全量收藏(ts 降序)内存切片,与主页预览 PAGE_SIZE 对齐。 */
class FavoriteDetailDataSource(
    private val favorites: FavoriteRepository,
) : PagingSource<Int, FavoriteEntry>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, FavoriteEntry> =
        try {
            val page = params.key ?: 0
            val all = favorites.allFavorites().first()
            val from = page * params.loadSize
            val entries = all.drop(from).take(params.loadSize)
            LoadResult.Page(
                data = entries,
                prevKey = if (page == 0) null else page - 1,
                nextKey = if (from + entries.size >= all.size) null else page + 1,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }

    override fun getRefreshKey(state: PagingState<Int, FavoriteEntry>): Int? =
        state.anchorPosition?.let { anchor -> (anchor / PAGE_SIZE).coerceAtLeast(0) }

    private companion object {
        const val PAGE_SIZE = 5
    }
}

class FavoriteDetailViewModel(
    private val favorites: FavoriteRepository,
    private val rows: TransitRowRepository,
) : ViewModel() {

    /**
     * 收藏分页(线路+站点,ts 降序)。
     * 必须是 VM 属性:collectAsLazyPagingItems 以 Flow 实例为 remember key,
     * 每次组合新建 Pager/Flow 会重置分页并重新加载。
     */
    val data: Flow<PagingData<FavoriteEntry>> =
        Pager(PagingConfig(pageSize = 5, initialLoadSize = 5, enablePlaceholders = false)) {
            FavoriteDetailDataSource(favorites)
        }.flow

    /** 行级数据:线路(收藏时记录的参照站/方向)或站点(首条到站)。 */
    fun observeRow(entry: FavoriteEntry): Flow<HomeRow> {
        val key = favoriteRowKey(entry.type, entry.refId)
        return when (entry.type) {
            FavoriteKind.ROUTE -> rows.routeRow(
                RouteRowRef(
                    key = key,
                    routeId = RouteId(entry.refId),
                    routeName = entry.name,
                    refStopId = entry.refStopId,
                    refDirectionId = entry.refDirectionId,
                ),
            ).map { HomeRow.Route(it) }

            FavoriteKind.STOP -> rows.stopRow(StopRowRef(key, StopId(entry.refId), entry.name))
                .map { HomeRow.Stop(it) }
        }
    }
}
