package io.allbus.feature.home

import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.feature.alert.AlertConfigBottomDialogContent
import java.time.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold

/** 详情列表底部追加的避让余量(§五.1 dock 避让;骨架自带导航栏 + 40dp,补齐 dock 高度差)。 */
private val detailBottomSpacing = 48.dp

/**
 * 面板详情屏壳:屏内自持 Mochi 紧凑标题页(宿主不包 Scaffold),顶栏标题/返回/操作由
 * [MochiLazyCompactTitleScaffold] 承载(§四 #10;返回语义 = [onNavigateUp],系统返回键
 * 由 [BackHandler] 接住)。列表底部留出空间避开浮动底栏与系统导航栏。
 * 原与主页 panel 的 sharedElement 过渡已随性能排查整体移除。
 */
@Composable
fun HomeDetailScaffold(
    panel: HomePanel,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    actions: @Composable RowScope.() -> Unit = {},
    titleRes: Int? = null,
    content: LazyListScope.() -> Unit,
) {
    BackHandler(onBack = onNavigateUp)
    MochiLazyCompactTitleScaffold(
        title = stringResource(titleRes ?: panel.titleRes),
        modifier = modifier.fillMaxSize(),
        listState = listState,
        navigationIcon = { MochiBackButton(onClick = onNavigateUp) },
        actions = actions,
    ) {
        content()
        item(key = "home-detail-bottom-clearance") {
            Spacer(Modifier.height(detailBottomSpacing))
        }
    }
}

/** 上车提醒配置弹层壳:行 → [AlertTarget] → 复选站点/提前量,确认后落 AlertRuleDao。 */
@Composable
fun AlertConfigSheet(
    target: AlertTarget?,
    onDismiss: () -> Unit,
    onConfirm: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (target == null) return
    val scope = rememberCoroutineScope()
    // 弹层壳换 MochiSheet(§四 #16):实色面板不做玻璃(§七.5);默认 Medium/Large 两档,
    // navigator 保持默认 null(单页弹层)。内容组件签名归 feature/alert(C 包),两包解耦。
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, modifier = modifier, onDismiss = onDismiss) {
        MochiSheetContent {
            AlertConfigBottomDialogContent(
                routeName = target.routeName,
                stopName = target.defaultStop.name,
                stops = target.stopNames,
                onConfirm = { stopName, leadMinutes ->
                    val stop = target.resolve(stopName)
                    // 先落库再收起弹层:收起会取消弹层作用域,不能先 dismiss
                    scope.launch {
                        onConfirm(stop.stopId, target.routeId, leadMinutes, target.site)
                        onDismiss()
                    }
                },
                onDismiss = onDismiss,
            )
        }
    }
}

/**
 * 记录分页刷新是否已启动(LazyPagingItems 首次收集前 refresh 是 NotLoading):
 * 没有「已启动」记忆,种子首帧会被误判成确认空。副作用进 [SideEffect],不污染组合。
 */
@Composable
fun rememberPagingRefreshStarted(items: LazyPagingItems<*>): Boolean {
    var refreshStarted by remember { mutableStateOf(false) }
    SideEffect {
        if (items.loadState.refresh is LoadState.Loading) refreshStarted = true
    }
    return refreshStarted
}

/**
 * 首载骨架可见性(整列表占位,不做逐项 loading):
 * - 仅当「无种子、尚未拿到过分页内容、且未确认空」时出现;
 * - 至少显示 [minVisibleMs],避免本地库/缓存秒回导致骨架一闪;
 * - 拿到内容或确认空后收起;此后的分页刷新保留旧内容,不再出现骨架。
 */
@Composable
fun rememberPagedSkeletonVisible(
    items: LazyPagingItems<*>,
    seed: List<*>,
    refreshStarted: Boolean,
    minVisibleMs: Long = 400L,
): Boolean {
    var hadContent by remember { mutableStateOf(false) }
    LaunchedEffect(items.itemCount) {
        if (items.itemCount > 0) hadContent = true
    }
    val confirmedEmpty = items.loadState.refresh is LoadState.NotLoading && refreshStarted && items.itemCount == 0
    val initialLoading = items.itemCount == 0 && !hadContent && seed.isEmpty() &&
        !confirmedEmpty && items.loadState.refresh !is LoadState.Error
    // 首帧就按首载态初始化,避免「先空态/转圈,再骨架」的二次闪动
    var visible by remember { mutableStateOf(initialLoading) }
    var shownAtMs by remember { mutableLongStateOf(if (initialLoading) SystemClock.uptimeMillis() else 0L) }
    LaunchedEffect(initialLoading) {
        if (initialLoading && !visible) {
            visible = true
            shownAtMs = SystemClock.uptimeMillis()
        }
    }
    LaunchedEffect(initialLoading, visible) {
        if (visible && !initialLoading) {
            val elapsed = SystemClock.uptimeMillis() - shownAtMs
            if (elapsed < minVisibleMs) delay(minVisibleMs - elapsed)
            visible = false
        }
    }
    return visible
}

/**
 * 分页行统一壳:种子打底 → 整列表骨架 / 空态 / 错误重试 / 追加加载,行内容交给 [row]。
 * 三张详情屏共用,本地 DAO 分页与远端 stop_nearby 分页同构。
 *
 * 载入表现(主流做法:整列表占位,不做逐项 loading):
 * - 首载且无种子 → [skeleton] × [skeletonCount] 铺满首屏;最短显示时长由屏级
 *   [rememberPagedSkeletonVisible] 控制(本地库秒回也不闪);
 * - 有内容后的分页刷新保留旧列表(骨架不再出现),追加只在底部显示 spinner;
 * - 空态仅在 refresh 已确认完成且无数据时出现;刷新错误且有种子/内容时不擦列表。
 * 种子([seed],主页预览快照)在分页 refresh 未确认前先渲染 —— 详情页首帧与主页同源同布局;
 * 种子行与分页行共用同一 key/contentType 函数,分页就绪切换时同 key/同类型节点保留。
 * [refreshStarted] 经 [rememberPagingRefreshStarted] 在屏级获取(builder lambda 非 composable 上下文)。
 * [contentType] 必填:漏传会让滚动回收无法复用同类型 item 的槽位。
 */
fun <T : Any> LazyListScope.pagedRows(
    items: LazyPagingItems<T>,
    seed: List<T>,
    refreshStarted: Boolean,
    skeletonVisible: Boolean,
    emptyText: String,
    key: ((T) -> Any)? = null,
    contentType: (T) -> Any?,
    skeletonCount: Int = DEFAULT_SKELETON_COUNT,
    skeleton: @Composable () -> Unit = { RouteListItemPlaceholder() },
    row: @Composable (T) -> Unit,
) {
    val confirmedEmpty = items.loadState.refresh is LoadState.NotLoading && refreshStarted
    when {
        // 无任何可展示内容时的错误才占满列表;有种子/已加载内容时保留内容(刷新失败不擦列表)
        items.loadState.refresh is LoadState.Error && items.itemCount == 0 && seed.isEmpty() -> item(key = "paged-error") {
            ErrorState(
                message = stringResource(R.string.home_detail_load_error),
                onRetry = { items.retry() },
            )
        }

        // 种子打底(首帧);种子与分页共用同一 key/contentType → 切换时同 key 同类型节点保留
        items.itemCount == 0 && seed.isNotEmpty() && !confirmedEmpty -> items(
            count = seed.size,
            key = { index -> key?.invoke(seed[index]) ?: index },
            contentType = { index -> contentType(seed[index]) },
        ) { index ->
            row(seed[index])
        }

        // 整列表首载骨架(只此一处占位;逐项 null 不做 loading)
        skeletonVisible -> items(
            count = skeletonCount,
            key = { index -> "paged-skeleton-$index" },
            contentType = { "skeleton" },
        ) { skeleton() }

        items.itemCount > 0 -> items(
            count = items.itemCount,
            key = key?.let { items.itemKey(it) },
            contentType = items.itemContentType(contentType),
        ) { index ->
            // enablePlaceholders=false:正常不会有 null;真出现也不做逐项占位
            items[index]?.let { row(it) }
        }

        confirmedEmpty -> item(key = "paged-empty") { MochiEmptyState(title = emptyText) }

        // 刷新期列表被清空但尚未确认空(罕见):单个整体 loading,而不是逐项骨架
        else -> item(key = "paged-loading") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                MochiActivityIndicator()
            }
        }
    }
    if (items.loadState.append is LoadState.Loading) {
        item(key = "paged-append") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                MochiActivityIndicator()
            }
        }
    }
}

/** 首载骨架条数:铺满常见一屏即可,不随数据量增长。 */
private const val DEFAULT_SKELETON_COUNT = 6

// region Preview

/** 详情屏壳:屏内顶栏自渲染;无外部依赖。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeDetailScaffoldPreview() {
    AllBusTheme(isDynamicColor = false) {
        HomeDetailScaffold(
            panel = HomePanel.HISTORY,
            onNavigateUp = {},
        ) {
            items(3) { index ->
                RouteRowItem(
                    row = previewDetailRouteState(index),
                    realtimeFlow = flowOf(RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2))),
                    showClockButton = true,
                )
            }
        }
    }
}

private fun previewDetailRouteState(index: Int): RouteRowState = RouteRowState(
    key = "history:route:$index",
    routeId = RouteId("1"),
    routeName = "1路",
    refStopId = StopId("s1"),
    refStopName = "中心站",
    headsign = "科技园区",
    stops = listOf(StopOnRoute(StopId("s1"), "中心站", 0)),
    firstBus = LocalTime.of(6, 0),
    lastBus = LocalTime.of(22, 30),
)

// endregion
