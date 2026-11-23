package io.allbus.feature.home

import android.content.res.Configuration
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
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
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.feature.alert.AlertConfigBottomDialogContent
import java.time.LocalTime
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.rememberMochiSheetState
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
    content: LazyListScope.() -> Unit,
) {
    BackHandler(onBack = onNavigateUp)
    val title = stringResource(panel.titleRes)
    MochiLazyCompactTitleScaffold(
        title = title,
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
    onConfirm: suspend (StopId, RouteId, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (target == null) return
    val scope = rememberCoroutineScope()
    // 弹层壳换 MochiSheet(§四 #16):实色面板不做玻璃(§七.5);默认 Medium/Large 两档,
    // navigator 保持默认 null(单页弹层)。内容组件签名归 feature/alert(C 包),两包解耦。
    val sheetState = rememberMochiSheetState()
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
                        onConfirm(stop.stopId, target.routeId, leadMinutes)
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
 * 分页行统一壳:种子打底 → 加载骨架 / 空态 / 错误重试 / 追加加载,行内容交给 [row]。
 * 三张详情屏共用,本地 DAO 分页与远端 stop_nearby 分页同构。
 *
 * 种子([seed],主页预览快照)在分页 refresh 未确认前先渲染 —— 详情页首帧与主页同源同布局;
 * 种子行与分页行共用同一 [key] 函数,分页就绪切换时同 key 节点保留
 * (原 [androidx.compose.foundation.lazy.LazyItemScope.animateItem] 插值/删除动画已随性能排查移除)。
 * 无种子时维持骨架/空态语义。
 * [refreshStarted] 经 [rememberPagingRefreshStarted] 在屏级获取(builder lambda 非 composable 上下文)。
 * [contentType] 必填:漏传会让滚动回收无法复用同类型 item 的槽位。
 */
fun <T : Any> LazyListScope.pagedRows(
    items: LazyPagingItems<T>,
    seed: List<T>,
    refreshStarted: Boolean,
    emptyText: String,
    key: ((T) -> Any)? = null,
    contentType: (T) -> Any?,
    placeholder: @Composable () -> Unit = { RouteListItemPlaceholder() },
    row: @Composable (T) -> Unit,
) {
    val confirmedEmpty = items.loadState.refresh is LoadState.NotLoading && refreshStarted
    when {
        items.loadState.refresh is LoadState.Error -> item(key = "paged-error") {
            ErrorState(
                message = stringResource(R.string.home_detail_load_error),
                onRetry = { items.retry() },
            )
        }

        // 种子打底(首帧);种子与分页共用同一 key → 切换时同 key 节点保留
        items.itemCount == 0 && seed.isNotEmpty() && !confirmedEmpty -> items(
            count = seed.size,
            key = { index -> key?.invoke(seed[index]) ?: index },
            contentType = { "seed" },
        ) { index ->
            row(seed[index])
        }

        items.itemCount == 0 && items.loadState.refresh is LoadState.Loading -> items(count = 3) { placeholder() }

        items.itemCount == 0 -> item(key = "paged-empty") { MochiEmptyState(title = emptyText) }

        else -> items(
            count = items.itemCount,
            key = key?.let { items.itemKey(it) },
            contentType = items.itemContentType(contentType),
        ) { index ->
            items[index]?.let { row(it) }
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
