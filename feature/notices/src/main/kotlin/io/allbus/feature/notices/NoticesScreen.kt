package io.allbus.feature.notices

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.RouteId
import io.allbus.core.model.TimeRange
import io.allbus.core.model.TransitError
import java.time.Instant
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiPopoverBox
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiTheme

/** 预览固定时钟(待生效判定可复现)。 */
internal val PreviewNow: Instant = Instant.parse("2026-12-17T00:00:00Z")

/**
 * 公告屏(设计稿「公告」+ 方案 §3.4):
 * 顶栏标题 + 右侧排序/操作菜单;筛选栏分段「全部/线路/站点」+ 未读数;
 * 列表按未读置顶/已读在下分组、组内 publishedAt 升/降序(纯函数 [buildNoticeRows])。
 *
 * Paging3 只负责游标分页;已读、筛选、排序、分组全部在本地已加载集合上进行,
 * 不在 PagingData 上做多次变换(同一 PagingData 只允许变换一次)。
 */
@Composable
fun NoticesScreen(
    viewModel: NoticesViewModel,
    modifier: Modifier = Modifier,
    /** 点击公告卡:先 markRead(id),再回调打开详情(工单 10 接入 NoticeDetail 路由)。 */
    onOpenNotice: (Notice) -> Unit = {},
) {
    val items = viewModel.notices.collectAsLazyPagingItems()
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val unreadCount by viewModel.unreadCount.collectAsStateWithLifecycle()
    val scopeFilter by viewModel.scopeFilter.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    val refreshState = items.loadState.refresh
    val refreshError = (refreshState as? LoadState.Error)?.error
    val transitError = (refreshError as? NoticeLoadException)?.error
    val unsupported = transitError is TransitError.Unsupported
    val appendState = items.loadState.append
    val appendLoadError = (appendState as? LoadState.Error)?.error
    val loadError = refreshError ?: appendLoadError?.takeIf { rows.isEmpty() }
    val loadErrorMessage = if (loadError != null && !unsupported) {
        errorText((loadError as? NoticeLoadException)?.error ?: TransitError.Network())
    } else {
        null
    }
    val appendErrorMessage = if (appendLoadError != null && rows.isNotEmpty()) {
        errorText((appendLoadError as? NoticeLoadException)?.error ?: TransitError.Network())
    } else {
        null
    }
    val loading = !unsupported && rows.isEmpty() && loadErrorMessage == null &&
        (refreshState is LoadState.Loading || appendState is LoadState.Loading)

    // 可见列表接近底部(或当前筛选结果为空但仍有后续页)时访问 Paging 末尾项,触发现有分页预取/追加。
    val currentRowCount by rememberUpdatedState(rows.size)
    LaunchedEffect(listState, items) {
        snapshotFlow {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val nearEnd = currentRowCount == 0 || lastVisible >= currentRowCount - 2
            val itemCount = items.itemCount
            val append = items.loadState.append
            val canAppend = itemCount > 0 && append is LoadState.NotLoading && !append.endOfPaginationReached
            nearEnd && canAppend
        }.collect { shouldAppend ->
            if (shouldAppend) {
                val lastIndex = items.itemCount - 1
                if (lastIndex >= 0) items[lastIndex]
            }
        }
    }

    val uriHandler = LocalUriHandler.current
    val openUrl: (String) -> Unit = remember(uriHandler) {
        { url -> runCatching { uriHandler.openUri(url) } }
    }

    NoticesContent(
        rows = rows,
        unreadCount = unreadCount,
        scopeFilter = scopeFilter,
        sortOrder = sortOrder,
        modifier = modifier,
        unsupported = unsupported,
        loading = loading,
        errorMessage = loadErrorMessage,
        appendLoading = appendState is LoadState.Loading && rows.isNotEmpty(),
        appendError = appendErrorMessage,
        listState = listState,
        onScopeFilterChange = viewModel::setScopeFilter,
        onSortOrderChange = viewModel::setSortOrder,
        onMarkAllRead = viewModel::markAllRead,
        onOpenUrl = openUrl,
        onRetry = { items.retry() },
        onNoticeClick = { notice ->
            viewModel.markRead(notice.id)
            onOpenNotice(notice)
        },
    )
}

@Composable
internal fun NoticesContent(
    rows: List<NoticeListRow>,
    unreadCount: Int,
    scopeFilter: NoticeScopeFilter,
    sortOrder: NoticeSortOrder,
    modifier: Modifier = Modifier,
    unsupported: Boolean = false,
    loading: Boolean = false,
    errorMessage: String? = null,
    appendLoading: Boolean = false,
    appendError: String? = null,
    listState: LazyListState = rememberLazyListState(),
    onScopeFilterChange: (NoticeScopeFilter) -> Unit = {},
    onSortOrderChange: (NoticeSortOrder) -> Unit = {},
    onMarkAllRead: () -> Unit = {},
    onOpenUrl: ((String) -> Unit)? = null,
    onRetry: () -> Unit = {},
    onNoticeClick: (Notice) -> Unit = {},
) {
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    AppScaffold(
        modifier = modifier,
        title = stringResource(R.string.notices_title),
        actions = {
            NoticeMenuButton(
                expanded = menuExpanded,
                onExpandedChange = { menuExpanded = it },
                sortOrder = sortOrder,
                onSortOrderChange = onSortOrderChange,
                onMarkAllRead = onMarkAllRead,
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (!unsupported) {
                NoticeFilterBar(
                    selected = scopeFilter,
                    unreadCount = unreadCount,
                    onSelect = onScopeFilterChange,
                )
            }
            NoticeListBody(
                rows = rows,
                unsupported = unsupported,
                loading = loading,
                errorMessage = errorMessage,
                appendLoading = appendLoading,
                appendError = appendError,
                listState = listState,
                onOpenUrl = onOpenUrl,
                onRetry = onRetry,
                onNoticeClick = onNoticeClick,
            )
        }
    }
}

/** 顶栏右侧图标按钮 + 排序/操作菜单(最新在前/最早在前/一键已读)。 */
@Composable
private fun NoticeMenuButton(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    sortOrder: NoticeSortOrder,
    onSortOrderChange: (NoticeSortOrder) -> Unit,
    onMarkAllRead: () -> Unit,
) {
    MochiPopoverBox(
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        width = 240.dp,
        align = MochiAlign.End,
        contentPadding = PaddingValues(8.dp),
        popover = {
            NoticeMenuContent(
                sortOrder = sortOrder,
                onSortOrderChange = { order ->
                    onSortOrderChange(order)
                    onExpandedChange(false)
                },
                onMarkAllRead = {
                    onMarkAllRead()
                    onExpandedChange(false)
                },
            )
        },
    ) {
        MochiBarIconButton(
            onClick = { onExpandedChange(!expanded) },
            modifier = Modifier.testTag("notice/menu"),
        ) {
            MochiIonicon(
                name = "ellipsis-horizontal",
                contentDescription = stringResource(R.string.notices_menu_cd),
            )
        }
    }
}

/** 排序/操作菜单内容(独立可测,不依赖浮层窗口)。 */
@Composable
internal fun NoticeMenuContent(
    sortOrder: NoticeSortOrder,
    modifier: Modifier = Modifier,
    onSortOrderChange: (NoticeSortOrder) -> Unit = {},
    onMarkAllRead: () -> Unit = {},
) {
    MochiListCard(modifier = modifier) {
        MochiListRow(
            title = stringResource(R.string.notices_sort_newest),
            onClick = { onSortOrderChange(NoticeSortOrder.NEWEST_FIRST) },
            checked = sortOrder == NoticeSortOrder.NEWEST_FIRST,
            modifier = Modifier.testTag("notice/menu/sort_newest"),
        )
        MochiListRow(
            title = stringResource(R.string.notices_sort_oldest),
            onClick = { onSortOrderChange(NoticeSortOrder.OLDEST_FIRST) },
            checked = sortOrder == NoticeSortOrder.OLDEST_FIRST,
            modifier = Modifier.testTag("notice/menu/sort_oldest"),
        )
        MochiListRow(
            title = stringResource(R.string.notices_mark_all_read),
            onClick = onMarkAllRead,
            leading = { MochiIonicon(name = "checkmark-done", contentDescription = null) },
            modifier = Modifier.testTag("notice/menu/mark_all_read"),
        )
    }
}

/** 筛选栏:作用域分段「全部 / 线路 / 站点」+ 右侧未读数。 */
@Composable
private fun NoticeFilterBar(
    selected: NoticeScopeFilter,
    unreadCount: Int,
    onSelect: (NoticeScopeFilter) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("notice/filters"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MochiSegmentedControl(
            selectedIndex = selected.ordinal,
            onSelect = { index -> onSelect(NoticeScopeFilter.entries[index]) },
            items = NoticeScopeFilter.entries.map { stringResource(it.labelRes()) }.toImmutableList(),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.notices_unread_count, unreadCount),
            style = MochiTheme.textStyles.labelMedium,
            color = if (unreadCount > 0) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("notice/unread-count"),
        )
    }
}

@Composable
private fun NoticeListBody(
    rows: List<NoticeListRow>,
    unsupported: Boolean,
    loading: Boolean,
    errorMessage: String?,
    appendLoading: Boolean,
    appendError: String?,
    listState: LazyListState,
    onOpenUrl: ((String) -> Unit)?,
    onRetry: () -> Unit,
    onNoticeClick: (Notice) -> Unit,
) {
    when {
        unsupported -> Text(
            stringResource(R.string.notices_unsupported),
            style = MochiTheme.textStyles.bodyMedium,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp).testTag("notice/unsupported"),
        )

        errorMessage != null -> ErrorState(
            message = errorMessage,
            onRetry = onRetry,
            modifier = Modifier.fillMaxWidth(),
        )

        loading -> Text(
            stringResource(R.string.notices_loading),
            modifier = Modifier.padding(16.dp).testTag("notice/loading"),
        )

        rows.isEmpty() -> Text(
            stringResource(R.string.notices_empty),
            style = MochiTheme.textStyles.bodyMedium,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp).testTag("notice/empty"),
        )

        else -> LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            items(
                items = rows,
                key = { row ->
                    when (row) {
                        is NoticeListRow.GroupHeader -> "notice/group-header/${row.group.name}"
                        is NoticeListRow.NoticeItem -> "notice/item/${row.notice.id}"
                    }
                },
                contentType = { row -> if (row is NoticeListRow.GroupHeader) "notice/header" else "notice/item" },
            ) { row ->
                when (row) {
                    is NoticeListRow.GroupHeader -> NoticeGroupHeader(row)
                    is NoticeListRow.NoticeItem -> NoticeCard(
                        notice = row.notice,
                        isRead = row.isRead,
                        type = row.type,
                        onOpenUrl = onOpenUrl,
                        onClick = { onNoticeClick(row.notice) },
                    )
                }
            }
            if (appendLoading) {
                item(key = "notice/append-loading") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MochiActivityIndicator()
                    }
                }
            }
            if (appendError != null) {
                item(key = "notice/append-error") {
                    ErrorState(message = appendError, onRetry = onRetry, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun NoticeGroupHeader(header: NoticeListRow.GroupHeader) {
    val label = when (header.group) {
        NoticeGroupKind.UNREAD -> stringResource(R.string.notices_group_unread)
        NoticeGroupKind.READ -> stringResource(R.string.notices_group_read)
    }
    Text(
        text = label,
        style = MochiTheme.textStyles.labelMedium,
        color = MochiTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .testTag("notice/group/${header.group.name.lowercase()}"),
    )
}

private fun NoticeScopeFilter.labelRes(): Int = when (this) {
    NoticeScopeFilter.ALL -> R.string.notices_filter_all
    NoticeScopeFilter.ROUTE -> R.string.notices_filter_route
    NoticeScopeFilter.STOP -> R.string.notices_filter_stop
}

// region Preview

/** 有未读(未读组置顶 + 已读组在下,含四类标签)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticesWithUnreadPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            NoticesContent(
                rows = buildNoticeRows(
                    notices = previewNotices(),
                    readIds = setOf("n-product", "n-system"),
                    now = PreviewNow,
                ),
                unreadCount = 2,
                scopeFilter = NoticeScopeFilter.ALL,
                sortOrder = NoticeSortOrder.NEWEST_FIRST,
                onOpenUrl = {},
            )
        }
    }
}

/** 全已读:合并为单流、无组头、未读数 0。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticesAllReadPreview() {
    val notices = previewNotices()
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            NoticesContent(
                rows = buildNoticeRows(
                    notices = notices,
                    readIds = notices.map(Notice::id).toSet(),
                    now = PreviewNow,
                ),
                unreadCount = 0,
                scopeFilter = NoticeScopeFilter.ALL,
                sortOrder = NoticeSortOrder.NEWEST_FIRST,
                onOpenUrl = {},
            )
        }
    }
}

/** 空态。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticesEmptyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            NoticesContent(
                rows = emptyList(),
                unreadCount = 0,
                scopeFilter = NoticeScopeFilter.ALL,
                sortOrder = NoticeSortOrder.NEWEST_FIRST,
                onOpenUrl = {},
            )
        }
    }
}

private fun previewNotices(): List<Notice> = listOf(
    Notice(
        id = "n-operation",
        title = "周末部分站点临时停靠调整",
        body = "受道路施工影响，3 个站点临时调整停靠位置。",
        publishedAt = Instant.parse("2026-12-05T02:00:00Z"),
        severity = NoticeSeverity.WARNING,
        cause = NoticeCause.CONSTRUCTION,
        effect = NoticeEffect.STOP_MOVED,
        scopes = listOf(NoticeScope(routeIds = setOf(RouteId("B737")))),
    ),
    Notice(
        id = "n-upcoming",
        title = "B737 线路时刻调整",
        body = "新时刻表将于 12 月 20 日起执行，生效前仍按现行时刻运行。",
        publishedAt = Instant.parse("2026-12-04T02:00:00Z"),
        activePeriods = listOf(TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null)),
    ),
    Notice(
        id = "n-product",
        title = "天气全屏页现已上线",
        body = "首页天气卡片可展开查看 7 日趋势与生活指数。",
        publishedAt = Instant.parse("2026-12-03T02:00:00Z"),
    ),
    Notice(
        id = "n-system",
        title = "隐私政策更新说明",
        body = "更新了个人信息收集与第三方共享说明。",
        publishedAt = Instant.parse("2026-11-20T02:00:00Z"),
    ),
)

// endregion
