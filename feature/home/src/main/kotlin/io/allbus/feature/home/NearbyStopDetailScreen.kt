package io.allbus.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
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
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.SiteId
import io.allbus.core.data.StopHit
import io.allbus.core.data.StopRowRef
import io.allbus.core.data.StopRowState
import io.allbus.core.data.TransitClient
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.data.nearbyStopRowKey
import io.allbus.core.data.stopNearbyFanout
import io.allbus.core.designsystem.semantic.StopBadgeSpec
import io.allbus.core.designsystem.semantic.stopBadgeSpecs
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.WheelchairAccessibility
import io.allbus.core.model.distanceMetersTo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ui.feice.mochi.theme.MochiTheme

/** 附近候选(分页单元):站 + 距离 + 静态线路数,详情卡片头部直接用。
 * [site] 随候选走(工单 02/14):跳转与行池都用它,不再建第二个池。 */
data class NearbyCandidate(
    val stopId: StopId,
    val name: String,
    val site: SiteId? = null,
    val distanceMeters: Double? = null,
    val routeCount: Int = 0,
    val platformCode: String? = null,
    val stopCode: String? = null,
    val wheelchair: WheelchairAccessibility = WheelchairAccessibility.UNKNOWN,
)

/** 附近详情顶栏地图钮(工单 19):仅开关开时由 [NearbyStopDetailScreen] 渲染。 */
@Composable
private fun NearbyMapBarButton(onClick: () -> Unit) {
    ui.feice.mochi.basic.MochiBarIconButton(
        onClick = onClick,
        modifier = Modifier.testTag("home/nearby-map-button"),
    ) {
        ui.feice.mochi.icons.MochiIonicon(
            name = "map",
            contentDescription = stringResource(R.string.home_nearby_map),
        )
    }
}

/** 附近卡标题徽标:站台码/站牌号/无障碍,无值 → 空列表(不渲染占位)。 */
internal fun nearbyBadgeSpecs(candidate: NearbyCandidate): List<StopBadgeSpec> =
    stopBadgeSpecs(candidate.platformCode, candidate.stopCode, candidate.wheelchair)

/**
 * 附近站点详情:候选按距离升序分页,每站一卡(标题行→站点详情)。
 * 分页未就绪前先渲染主页预览种子(同 key 同布局,首帧无跳变);
 * 卡内每条线路与主页共用同一 [NearbyStopCard](带上车提醒),整卡经行池续上主页已热的数据。
 */
@Composable
fun NearbyStopDetailScreen(
    onNavigateRoute: (String, String, SiteId?) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    onNavigateUp: () -> Unit,
    viewModel: NearbyStopDetailViewModel,
    modifier: Modifier = Modifier,
    /** 「显示地图」开关(工单 19,默认关):开启时顶栏右侧加地图钮,关闭不出现。 */
    mapEnabled: Boolean = false,
    /** 打开独立地图页(宿主压栈 AppRoute.NearbyMap)。 */
    onNavigateToNearbyMap: () -> Unit = {},
) {
    val pagingItems = viewModel.data.collectAsLazyPagingItems()
    val refreshStarted = rememberPagingRefreshStarted(pagingItems)
    val skeletonVisible = rememberPagedSkeletonVisible(pagingItems, viewModel.seedCandidates, refreshStarted)
    var alertTarget by remember { mutableStateOf<AlertTarget?>(null) }
    val emptyText = stringResource(HomePanel.NEARBY.emptyRes)
    HomeDetailScaffold(
        panel = HomePanel.NEARBY,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
        // 入口落点(工单 19):顶栏右侧地图钮 —— 本屏是分页列表,列表内再加按钮会随滚动消失,
        // 顶栏常驻更贴「看附近地图分布」的任务;开关关时 actions 为空,不改变既有布局。
        actions = {
            if (mapEnabled) {
                NearbyMapBarButton(onClick = onNavigateToNearbyMap)
            }
        },
    ) {
        pagedRows(
            items = pagingItems,
            seed = viewModel.seedCandidates,
            refreshStarted = refreshStarted,
            skeletonVisible = skeletonVisible,
            emptyText = emptyText,
            key = { it.stopId.raw },
            contentType = { "nearby-stop" },
        ) { candidate ->
            // 首帧由种子(主页预览的线路/到站)打底;真实数据来自同一行池(SWR 快照即时续上)
            val rowFlow = remember(candidate) { viewModel.observeRow(candidate) }
            val row by rowFlow.collectAsStateWithLifecycle(initialValue = viewModel.seedRow(candidate))
            val state = row?.state
            NearbyStopCard(
                stopName = state?.stopName ?: candidate.name,
                meta = stopMeta(candidate.distanceMeters, state?.routes?.size ?: candidate.routeCount),
                loading = state?.loading ?: true,
                routes = state?.routes.orEmpty(),
                showClockButton = true,
                badges = nearbyBadgeSpecs(candidate),
                // H4:详情列表显示附近线路卡,底行「在 xxx 站上车」(见 PaneListItem)
                showBoardingFooter = true,
                modifier = Modifier.padding(vertical = 4.dp),
                onOpenStop = { onNavigateStop(candidate.stopId.raw, candidate.site) },
                onNavigateRoute = { routeId, routeName -> onNavigateRoute(routeId.raw, routeName, candidate.site) },
                onClickClock = { route -> state?.let { alertTarget = it.alertTarget(route) } },
            )
        }
    }
    AlertConfigSheet(target = alertTarget, onDismiss = { alertTarget = null }, onConfirm = onSaveAlertRule)
}

/**
 * 附近候选分页源(工单 06:与主页同一数据源 stopNearbyFanout——同范围筛选、同距离过滤):
 * 定位点 → 扇出(距离升序,带来源站点)按行偏移切片;未定位/无范围内站点 → 空页。
 * key = 行偏移(非页号):Paging 首载 initialLoadSize = 3×pageSize 而 append 用 pageSize,
 * 页号 × loadSize 会在 append 时重载已载区间 → LazyColumn 重复 key 崩溃(真实事故)。
 */
class NearbyStopDetailDataSource(
    private val client: TransitClient,
    private val location: LocationProvider,
) : PagingSource<Int, NearbyCandidate>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, NearbyCandidate> =
        try {
            val from = params.key ?: 0
            val origin = location.lastKnownLocation()
            val candidates = if (origin == null) {
                emptyList()
            } else {
                // 与主页 HomeViewModel 同源:stopNearbyFanout(范围筛选 + 2km 上限)
                client.stopNearbyFanout(origin).items.map { it.toCandidate(origin) }
            }
            val data = candidates.drop(from).take(params.loadSize)
            val next = from + data.size
            LoadResult.Page(
                data = data,
                prevKey = (from - params.loadSize).takeIf { it >= 0 },
                nextKey = if (next >= candidates.size) null else next,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }

    /** 刷新锚点向下取整到页界:与 append/prepend 的 pageSize 分块对齐,prepend 不重叠。 */
    override fun getRefreshKey(state: PagingState<Int, NearbyCandidate>): Int? =
        state.anchorPosition?.let { anchor -> (anchor / PAGE_SIZE) * PAGE_SIZE }

    private fun StopHit.toCandidate(origin: GeoPoint) = NearbyCandidate(
        stopId = summary.id,
        name = summary.name,
        site = site,
        distanceMeters = summary.position?.let { origin.distanceMetersTo(it) },
        routeCount = summary.routeIds.size,
        platformCode = summary.platformCode,
        stopCode = summary.stopCode,
        wheelchair = summary.wheelchairBoarding,
    )

    private companion object {
        const val PAGE_SIZE = DETAIL_PAGE_SIZE
    }
}

class NearbyStopDetailViewModel(
    private val client: TransitClient,
    private val location: LocationProvider,
    private val rows: TransitRowRepository,
    private val preview: HomePanelPreview,
) : ViewModel() {

    /** 过渡种子:主页预览快照映射为候选(VM 构造时定型)。 */
    val seedCandidates: List<NearbyCandidate> = preview.nearby.map { it.toCandidate() }

    /**
     * 附近候选分页(距离升序)。
     * 必须是 VM 属性 + cachedIn:collectAsLazyPagingItems 以 Flow 实例为 remember key,
     * 每次组合新建 Pager/Flow 会重置分页;cachedIn 在 viewModelScope 共享同一上游。
     */
    val data: Flow<PagingData<NearbyCandidate>> =
        Pager(PagingConfig(pageSize = DETAIL_PAGE_SIZE, enablePlaceholders = false)) {
            NearbyStopDetailDataSource(client, location)
        }.flow
            .cachedIn(viewModelScope)

    /** 种子站的行初始值:主页预览的线路/到站直接打底(非种子站为 null → 卡内骨架)。 */
    fun seedRow(candidate: NearbyCandidate): HomeRow.Stop? =
        preview.nearby.firstOrNull { it.stopId == candidate.stopId }?.let { seed ->
            HomeRow.Stop(
                StopRowState(
                    key = nearbyStopRowKey(candidate.stopId, candidate.site),
                    stopId = candidate.stopId,
                    stopName = seed.name,
                    routes = seed.routes,
                    loading = seed.loading,
                ),
            )
        }

    /** 站点行数据:每条线路的到站 + 该线路在本站是否已设提醒(与主页附近卡同一行池)。 */
    fun observeRow(candidate: NearbyCandidate): Flow<HomeRow.Stop> =
        rows.stopRow(
            StopRowRef(nearbyStopRowKey(candidate.stopId, candidate.site), candidate.stopId, candidate.name, site = candidate.site),
        )
            .map { HomeRow.Stop(it) }

    private fun NearbyStop.toCandidate() = NearbyCandidate(
        stopId = stopId,
        name = name,
        site = site,
        distanceMeters = distanceMeters,
        routeCount = routeCount,
    )
}

// region Preview

/** 附近详情整屏:顶栏「附近」+ 附近站点卡(详情形态显示「在 xxx 站上车」底行;浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NearbyStopDetailPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            HomeDetailScaffold(panel = HomePanel.NEARBY, onNavigateUp = {}) {
                items(previewNearbyStops(), key = { it.stopId.raw }) { stop ->
                    NearbyStopCard(
                        stopName = stop.name,
                        meta = stopMeta(stop.distanceMeters, stop.routes.size),
                        loading = false,
                        routes = stop.routes,
                        showClockButton = true,
                        showBoardingFooter = true,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

// endregion
