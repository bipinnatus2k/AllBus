package io.allbus.feature.notices

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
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
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiPopoverBox
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/** 预览固定时钟(待生效判定可复现)。 */
internal val PreviewNow: Instant = Instant.parse("2026-12-17T00:00:00Z")

/**
 * 公告屏(v3 设计稿「公告」+ 方案 §3.4):
 * 紧凑顶栏「公告」+ 操作菜单;筛选分段「全部/线路/站点」+ 未读数;
 * 列表按未读置顶/已读在下分组、组内 publishedAt 升/降序(纯函数 [buildNoticeRows])。
 *
 * 分页直接由 Paging3 驱动:分页流经 [collectAsLazyPagingItems] 消费,本地已读/筛选/排序/分组
 * 只作用于已加载集合;尾部哨兵进入组合时访问 Paging 末项,触发布局库自身的预取/追加。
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
    val uriHandler = LocalUriHandler.current
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    val ui = noticesLoadUi(items, rows)
    val callbacks = NoticesListCallbacks(
        onRetry = { items.retry() },
        onRead = viewModel::markRead,
        onOpenNotice = onOpenNotice,
        openUrl = { url -> runCatching { uriHandler.openUri(url) } },
    )

    MochiLazyCompactTitleScaffold(
        modifier = modifier,
        title = stringResource(R.string.notices_title),
        actions = {
            NoticeMenuButton(
                expanded = menuExpanded,
                onExpandedChange = { menuExpanded = it },
                sortOrder = sortOrder,
                onSortOrderChange = viewModel::setSortOrder,
                onMarkAllRead = viewModel::markAllRead,
            )
        },
        contentSpacing = 12.dp,
    ) {
        if (!ui.unsupported) {
            item(key = "notice/filters", contentType = "filters") {
                NoticeFilterBar(
                    selected = scopeFilter,
                    unreadCount = unreadCount,
                    onSelect = viewModel::setScopeFilter,
                )
            }
        }
        noticesBody(items, rows, ui, callbacks)
        if (rows.isNotEmpty() && ui.appendLoading) {
            item(key = "notice/append-loading", contentType = "append") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MochiActivityIndicator()
                }
            }
        }
        if (ui.appendErrorMessage != null) {
            item(key = "notice/append-error", contentType = "append") {
                ErrorState(
                    message = ui.appendErrorMessage,
                    onRetry = callbacks.onRetry,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (!ui.unsupported && items.itemCount > 0 && !ui.pagingDone) {
            item(key = "notice/paging-sentinel", contentType = "sentinel") {
                PagingLoadSentinel(items)
            }
        }
    }
}

private data class NoticesLoadUi(
    val unsupported: Boolean,
    val loadErrorMessage: String?,
    val appendErrorMessage: String?,
    val loading: Boolean,
    val confirmedEmpty: Boolean,
    val appendLoading: Boolean,
    val pagingDone: Boolean,
)

private class NoticesListCallbacks(
    val onRetry: () -> Unit,
    val onRead: (String) -> Unit,
    val onOpenNotice: (Notice) -> Unit,
    val openUrl: (String) -> Unit,
)

@Composable
private fun noticesLoadUi(
    items: LazyPagingItems<Notice>,
    rows: List<NoticeListRow>,
): NoticesLoadUi {
    val refreshError = items.loadState.refresh as? LoadState.Error
    val appendError = items.loadState.append as? LoadState.Error
    val unsupported = (refreshError?.error as? NoticeLoadException)?.error is TransitError.Unsupported
    val loadErrorMessage = refreshError?.takeIf { !unsupported }?.let { errorText(it.transitError()) }
    val appendErrorMessage = appendError?.takeIf { rows.isNotEmpty() }?.let { errorText(it.transitError()) }
    val refreshLoading = items.loadState.refresh is LoadState.Loading
    val appendLoading = items.loadState.append is LoadState.Loading
    val pagingDone = items.loadState.append.endOfPaginationReached && !refreshLoading
    val waitingForPages = rows.isEmpty() && !unsupported && loadErrorMessage == null && !pagingDone
    val loading = rows.isEmpty() && (refreshLoading || appendLoading || waitingForPages) && loadErrorMessage == null
    val confirmedEmpty = rows.isEmpty() && !unsupported && !loading && loadErrorMessage == null && pagingDone
    return NoticesLoadUi(
        unsupported = unsupported,
        loadErrorMessage = loadErrorMessage,
        appendErrorMessage = appendErrorMessage,
        loading = loading,
        confirmedEmpty = confirmedEmpty,
        appendLoading = appendLoading,
        pagingDone = pagingDone,
    )
}

private fun LazyListScope.noticesBody(
    items: LazyPagingItems<Notice>,
    rows: List<NoticeListRow>,
    ui: NoticesLoadUi,
    callbacks: NoticesListCallbacks,
) {
    when {
        ui.unsupported -> item(key = "notice/unsupported", contentType = "state") {
            MochiEmptyState(
                title = stringResource(R.string.notices_unsupported),
                modifier = Modifier.fillMaxWidth().testTag("notice/unsupported"),
            )
        }

        ui.loadErrorMessage != null && rows.isEmpty() -> item(key = "notice/error", contentType = "state") {
            ErrorState(
                message = ui.loadErrorMessage,
                onRetry = callbacks.onRetry,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        ui.loading -> item(key = "notice/loading", contentType = "state") {
            Text(
                text = stringResource(R.string.notices_loading),
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp).testTag("notice/loading"),
            )
        }

        ui.confirmedEmpty -> item(key = "notice/empty", contentType = "state") {
            MochiEmptyState(
                title = stringResource(R.string.notices_empty),
                modifier = Modifier.fillMaxWidth().testTag("notice/empty"),
            )
        }

        else -> items(
            items = rows,
            key = { row ->
                when (row) {
                    is NoticeListRow.GroupHeader -> "notice/group-header/${row.group.name}"
                    is NoticeListRow.NoticeItem -> "notice/item/${row.notice.id}"
                }
            },
            contentType = { row ->
                if (row is NoticeListRow.GroupHeader) "notice/header" else "notice/item"
            },
        ) { row ->
            when (row) {
                is NoticeListRow.GroupHeader -> NoticeGroupHeader(row)
                is NoticeListRow.NoticeItem -> NoticeCard(
                    notice = row.notice,
                    isRead = row.isRead,
                    type = row.type,
                    onOpenUrl = callbacks.openUrl,
                    onClick = {
                        callbacks.onRead(row.notice.id)
                        callbacks.onOpenNotice(row.notice)
                    },
                )
            }
        }
    }
}

/**
 * Paging 预取哨兵:进入组合(接近列表底部)时访问最后一个已加载项,
 * 让 Paging3 按自己的 prefetchDistance 追加下一页,不再手写可见项扫描。
 */
@Composable
private fun PagingLoadSentinel(items: LazyPagingItems<Notice>) {
    val lastIndex = items.itemCount - 1
    LaunchedEffect(lastIndex) {
        if (lastIndex >= 0) items[lastIndex]
    }
    Box(Modifier.fillMaxWidth().height(1.dp))
}

private fun LoadState.Error.transitError(): TransitError =
    (error as? NoticeLoadException)?.error ?: TransitError.Network()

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
        modifier = Modifier.fillMaxWidth().testTag("notice/filters"),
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
            .padding(top = 4.dp)
            .testTag("notice/group/${header.group.name.lowercase()}"),
    )
}

private fun NoticeScopeFilter.labelRes(): Int = when (this) {
    NoticeScopeFilter.ALL -> R.string.notices_filter_all
    NoticeScopeFilter.ROUTE -> R.string.notices_filter_route
    NoticeScopeFilter.STOP -> R.string.notices_filter_stop
}

// region Preview

/** 有未读整屏:未读组置顶 + 已读组在下,含四类标签(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticesWithUnreadPreview() {
    AllBusTheme(isDynamicColor = false) {
        NoticesPreview(
            rows = buildNoticeRows(
                notices = previewNotices(),
                readIds = setOf("n-product", "n-system"),
                now = PreviewNow,
            ),
            unreadCount = 2,
        )
    }
}

/** 全已读整屏:合并为单流、无组头、未读数 0(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticesAllReadPreview() {
    val notices = previewNotices()
    AllBusTheme(isDynamicColor = false) {
        NoticesPreview(
            rows = buildNoticeRows(notices, notices.map(Notice::id).toSet(), now = PreviewNow),
            unreadCount = 0,
        )
    }
}

@Composable
private fun NoticesPreview(
    rows: List<NoticeListRow>,
    unreadCount: Int,
) {
    Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
        MochiLazyCompactTitleScaffold(
            title = stringResource(R.string.notices_title),
            actions = {
                NoticeMenuButton(
                    expanded = false,
                    onExpandedChange = {},
                    sortOrder = NoticeSortOrder.NEWEST_FIRST,
                    onSortOrderChange = {},
                    onMarkAllRead = {},
                )
            },
            contentSpacing = 12.dp,
        ) {
            item(key = "preview/filters") {
                NoticeFilterBar(
                    selected = NoticeScopeFilter.ALL,
                    unreadCount = unreadCount,
                    onSelect = {},
                )
            }
            items(
                items = rows,
                key = { row ->
                    when (row) {
                        is NoticeListRow.GroupHeader -> "preview/group/${row.group.name}"
                        is NoticeListRow.NoticeItem -> "preview/item/${row.notice.id}"
                    }
                },
            ) { row ->
                when (row) {
                    is NoticeListRow.GroupHeader -> NoticeGroupHeader(row)
                    is NoticeListRow.NoticeItem -> NoticeCard(
                        notice = row.notice,
                        isRead = row.isRead,
                        type = row.type,
                        now = PreviewNow,
                    )
                }
            }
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
