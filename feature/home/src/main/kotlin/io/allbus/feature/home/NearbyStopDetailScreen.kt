package io.allbus.feature.home

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onVisibilityChanged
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
import io.allbus.core.component.layout.sharedCardBounds
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.StopRowRef
import io.allbus.core.data.TransitClient
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.data.nearbyStopRowKey
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.distanceMetersTo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 附近候选(分页单元):站 + 距离 + 静态线路数,详情卡片头部直接用。 */
data class NearbyCandidate(
    val stopId: StopId,
    val name: String,
    val distanceMeters: Double? = null,
    val routeCount: Int = 0,
)

/**
 * 附近站点详情:候选按距离升序分页,每站一卡(标题行→站点详情),
 * 卡内每条线路用与主页收藏/历史同一个 [RouteListItem](带上车提醒),整卡与主页附近卡共享 bounds。
 */
@Composable
fun NearbyStopDetailScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onNavigateRoute: (String) -> Unit,
    onNavigateStop: (String) -> Unit,
    onSaveAlertRule: suspend (StopId, RouteId, Int) -> Unit,
    onNavigateUp: () -> Unit,
    viewModel: NearbyStopDetailViewModel,
    modifier: Modifier = Modifier,
) {
    val pagingItems = viewModel.data.collectAsLazyPagingItems()
    var alertTarget by remember { mutableStateOf<AlertTarget?>(null) }
    val emptyText = stringResource(HomePanel.NEARBY.emptyRes)
    HomeDetailScaffold(
        panel = HomePanel.NEARBY,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    ) {
        pagedRows(
            items = pagingItems,
            emptyText = emptyText,
            key = { it.stopId.raw },
            contentType = { "nearby-stop" },
        ) { candidate ->
            val rowFlow = remember(candidate) { viewModel.observeRow(candidate) }
            val row by rowFlow.collectAsStateWithLifecycle(initialValue = null)
            NearbyCandidateCard(
                candidate = candidate,
                row = row,
                sharedKey = nearbyStopRowKey(candidate.stopId),
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                onOpenStop = { onNavigateStop(candidate.stopId.raw) },
                onNavigateRoute = onNavigateRoute,
                onClickClock = { alertTarget = it },
            )
        }
    }
    AlertConfigSheet(target = alertTarget, onDismiss = { alertTarget = null }, onConfirm = onSaveAlertRule)
}

@Composable
private fun NearbyCandidateCard(
    candidate: NearbyCandidate,
    row: HomeRow.Stop?,
    sharedKey: String,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenStop: () -> Unit,
    onNavigateRoute: (String) -> Unit,
    onClickClock: (AlertTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = row?.state
    // 长列表:可见后才挂共享元素,避免预取 item 提前实例化过渡状态。
    var visible by remember { mutableStateOf(false) }
    StopCard(
        stopName = state?.stopName ?: candidate.name,
        meta = stopMeta(candidate.distanceMeters, state?.routes?.size ?: candidate.routeCount),
        onOpenStop = onOpenStop,
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .onVisibilityChanged(minFractionVisible = 0.001f) { visible = it }
            .then(
                if (visible) {
                    Modifier.sharedCardBounds(sharedKey, sharedTransitionScope, animatedVisibilityScope)
                } else {
                    Modifier
                },
            )
            .testTag("nearby/stop-card"),
    ) {
        when {
            state == null || state.loading -> RouteListItemPlaceholder()
            state.routes.isEmpty() -> Text(
                text = stringResource(R.string.home_row_no_realtime),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp),
            )

            else -> state.routes.forEach { route ->
                RouteListItem(
                    row = RouteRowUi(
                        routeName = route.routeName,
                        stopName = state.stopName,
                        hasClock = route.hasClock,
                        arrival = route.arrivals.firstOrNull(),
                        fallbackText = if (route.arrivals.isEmpty()) noRealtimeText() else null,
                        showSetClockButton = true,
                    ),
                    onClick = { onNavigateRoute(route.routeId.raw) },
                    onClickSetClock = { onClickClock(state.alertTarget(route)) },
                )
            }
        }
    }
}

/** 附近候选分页源:定位点 → 后端 stop_nearby(距离升序)按页切片;未定位/后端不支持 → 空页。 */
class NearbyStopDetailDataSource(
    private val client: TransitClient,
    private val location: LocationProvider,
) : PagingSource<Int, NearbyCandidate>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, NearbyCandidate> =
        try {
            val page = params.key ?: 0
            val origin = location.lastKnownLocation()
            val candidates = if (origin == null) {
                emptyList()
            } else {
                client.stopNearby(origin).getOrNull().orEmpty().map { it.toCandidate(origin) }
            }
            val from = page * params.loadSize
            val data = candidates.drop(from).take(params.loadSize)
            LoadResult.Page(
                data = data,
                prevKey = if (page == 0) null else page - 1,
                nextKey = if (from + data.size >= candidates.size) null else page + 1,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }

    override fun getRefreshKey(state: PagingState<Int, NearbyCandidate>): Int? =
        state.anchorPosition?.let { anchor -> (anchor / PAGE_SIZE).coerceAtLeast(0) }

    private fun StopSummary.toCandidate(origin: GeoPoint) = NearbyCandidate(
        stopId = id,
        name = name,
        distanceMeters = position?.let { origin.distanceMetersTo(it) },
        routeCount = routeIds.size,
    )

    private companion object {
        const val PAGE_SIZE = DETAIL_PAGE_SIZE
    }
}

class NearbyStopDetailViewModel(
    private val client: TransitClient,
    private val location: LocationProvider,
    private val rows: TransitRowRepository,
) : ViewModel() {

    /**
     * 附近候选分页(距离升序)。
     * 必须是 VM 属性:collectAsLazyPagingItems 以 Flow 实例为 remember key,
     * 每次组合新建 Pager/Flow 会重置分页并重新加载。
     */
    val data: Flow<PagingData<NearbyCandidate>> =
        Pager(PagingConfig(pageSize = DETAIL_PAGE_SIZE, enablePlaceholders = false)) {
            NearbyStopDetailDataSource(client, location)
        }.flow

    /** 站点行数据:每条线路的到站 + 该线路在本站是否已设提醒。 */
    fun observeRow(candidate: NearbyCandidate): Flow<HomeRow.Stop> =
        rows.stopRow(StopRowRef(nearbyStopRowKey(candidate.stopId), candidate.stopId, candidate.name))
            .map { HomeRow.Stop(it) }
}
