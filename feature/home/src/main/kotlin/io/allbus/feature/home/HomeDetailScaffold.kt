package io.allbus.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.designsystem.semantic.EmptyState
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.feature.alert.AlertConfigBottomDialogContent
import kotlinx.coroutines.launch

/**
 * 面板详情屏壳:隐藏宿主顶栏,屏内渲染自己的顶栏 —— 宿主顶栏在 SharedTransitionLayout 之外,
 * 只有屏内标题才能与主页 panel 标题做 sharedBounds(同一 key = [HomePanel.titleKey])。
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
                        Modifier.sharedBounds(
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
            modifier = Modifier.fillMaxSize(),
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
 * 分页行统一壳:加载骨架 / 空态 / 错误重试 / 追加加载,行内容交给 [row]。
 * 三张详情屏共用,本地 DAO 分页与远端 stop_nearby 分页同构。
 * [contentType] 必填:漏传会让滚动回收无法复用同类型 item 的槽位。
 */
fun <T : Any> LazyListScope.pagedRows(
    items: LazyPagingItems<T>,
    emptyText: String,
    key: ((T) -> Any)? = null,
    contentType: (T) -> Any?,
    placeholder: @Composable () -> Unit = { RouteListItemPlaceholder() },
    row: @Composable (T) -> Unit,
) {
    when (val refresh = items.loadState.refresh) {
        is LoadState.Loading -> if (items.itemCount == 0) {
            items(count = 3) { placeholder() }
        }

        is LoadState.Error -> item(key = "paged-error") {
            ErrorState(
                message = stringResource(R.string.home_detail_load_error),
                onRetry = { items.retry() },
            )
        }

        is LoadState.NotLoading -> if (items.itemCount == 0) {
            item(key = "paged-empty") { EmptyState(emptyText) }
        }
    }
    items(
        count = items.itemCount,
        key = key?.let { items.itemKey(it) },
        contentType = items.itemContentType(contentType),
    ) { index ->
        items[index]?.let { row(it) }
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
