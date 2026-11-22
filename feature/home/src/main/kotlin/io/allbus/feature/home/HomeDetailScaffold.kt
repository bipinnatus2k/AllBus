package io.allbus.feature.home

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.allbus.core.component.layout.LocalTopBarState
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.component.layout.TopBarState
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.designsystem.semantic.EmptyState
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

/**
 * 面板详情屏壳:隐藏宿主顶栏,屏内渲染自己的顶栏 —— 宿主顶栏在 SharedTransitionLayout 之外,
 * 只有屏内标题才能与主页 panel 标题做 sharedElement(同一 key = [HomePanel.titleKey]);
 * 列表容器与主页 panel 内容列同 key = [HomePanel.contentKey](整列表过渡)。
 * 列表统一留出底部空间避开浮动底栏。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDetailScaffold(
    panel: HomePanel,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    actions: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    ProvideTopBarConfig(TopBarConfig(visible = false))
    BackHandler(onBack = onNavigateUp)
    val title = stringResource(panel.titleRes)
    Column(modifier.fillMaxSize()) {
        CenterAlignedTopAppBar(
            title = {
                Text(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = with(sharedTransitionScope) {
                        Modifier.sharedElement(
                            sharedContentState = rememberSharedContentState(panel.titleKey),
                            animatedVisibilityScope = animatedVisibilityScope,
                        )
                    },
                )
            },
            navigationIcon = {
                IconButton(onClick = onNavigateUp) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.home_detail_back),
                    )
                }
            },
            actions = actions,
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    with(sharedTransitionScope) {
                        Modifier.sharedElement(
                            sharedContentState = rememberSharedContentState(panel.contentKey),
                            animatedVisibilityScope = animatedVisibilityScope,
                        )
                    },
                ),
            state = listState,
            contentPadding = PaddingValues(bottom = 96.dp),
            content = content,
        )
    }
}

/** 上车提醒配置弹层壳:行 → [AlertTarget] → 复选站点/提前量,确认后落 AlertRuleDao。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertConfigSheet(
    target: AlertTarget?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onConfirm: suspend (StopId, RouteId, Int) -> Unit,
) {
    if (target == null) return
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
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
 * 种子([seed],主页预览快照)在分页 refresh 未确认前先渲染 —— 详情页过渡首帧与主页同源同布局;
 * 种子行与分页行共用同一 [key] 函数,分页就绪切换时同 key 节点保留,新增项淡入、失效种子淡出
 * ([Modifier.animateItem] 完成插值/删除动画)。无种子时维持骨架/空态语义。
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

        // 种子打底(过渡首帧);种子与分页共用同一 key → 切换时同 key 节点保留
        items.itemCount == 0 && seed.isNotEmpty() && !confirmedEmpty -> items(
            count = seed.size,
            key = { index -> key?.invoke(seed[index]) ?: index },
            contentType = { "seed" },
        ) { index ->
            Box(Modifier.animateItem()) { row(seed[index]) }
        }

        items.itemCount == 0 && items.loadState.refresh is LoadState.Loading -> items(count = 3) { placeholder() }

        items.itemCount == 0 -> item(key = "paged-empty") { EmptyState(emptyText) }

        else -> items(
            count = items.itemCount,
            key = key?.let { items.itemKey(it) },
            contentType = items.itemContentType(contentType),
        ) { index ->
            Box(Modifier.animateItem()) {
                items[index]?.let { row(it) }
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
                CircularProgressIndicator()
            }
        }
    }
}

// region Preview

/** 详情屏壳:屏内顶栏标题与列表容器各持 sharedElement key(与主页 panel 配对);TopBarState 由预览自供。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeDetailScaffoldPreview() {
    AllBusTheme(isDynamicColor = false) {
        CompositionLocalProvider(LocalTopBarState provides remember { TopBarState() }) {
            SharedTransitionLayout {
                AnimatedContent(targetState = Unit) { targetState ->
                    val transitionScope = this
                    HomeDetailScaffold(
                        panel = HomePanel.HISTORY,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = transitionScope,
                        onNavigateUp = {},
                    ) {
                        items(3) { index ->
                            RouteRowItem(
                                row = previewDetailRouteState(index),
                                realtimeFlow = flowOf(RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2))),
                                showClockButton = true,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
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
