@file:Suppress("TooManyFunctions") // 屏 + 列表项 + 整屏预览样本同文件集中表达

package io.allbus.feature.search

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.backend.BackendId
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.R as DesignsystemR
import io.allbus.core.designsystem.semantic.RouteArrivalRow
import io.allbus.core.designsystem.semantic.RouteBadge
import io.allbus.core.designsystem.semantic.RouteCard
import io.allbus.core.designsystem.semantic.StopBadges
import io.allbus.core.designsystem.semantic.stopBadgeSpecs
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopLocationType
import io.allbus.core.model.StopSummary
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/** 分组卡/历史区间距(§5.1 间距节奏;LazyColumn spacedBy 的值须同步给 mochiListSection)。 */
private val ResultItemSpacing = 12.dp

/**
 * 搜索屏(docs/architecture.md §12;v3 对齐工单 08 两态):
 * - 初始态(设计稿「搜索/初始」):大标题「搜索」+ 搜索框(占位「搜索线路、站点」,无尾随 mic)
 *   +「最近搜索 [清除]」chips(清除清空全部;长按进编辑态删单条,编辑态显示「完成」)
 *   +「快捷筛选」标题与居中分段 +「最近浏览」简条目组(Q-d,无数据整组不渲染);
 *   「常用地点」整节已删(N6/N7)。
 * - 结果态(设计稿「搜索/结果」):标题「搜索结果」+ 搜索框 + 居中分段(无「快捷筛选」标题,
 *   选「全部」= 线路 + 站点混排)+「N 个结果」本地计数 + 无分组头的线路/站点卡片流;
 *   无结果走 States「没有找到相关结果」;整页错误走 States「网络连接异常」;
 *   部分失败在结果区给轻提示与重试(N5)。
 * 分段口径:两态同一个 [SearchFilterKind] 状态,初始态点选即进入结果态,筛选只本地过滤。
 */
@Composable
fun SearchScreen(
    onNavigateRoute: (SiteId, RouteSummary) -> Unit,
    viewModel: SearchViewModel,
    modifier: Modifier = Modifier,
    onNavigateStop: (SiteId, String) -> Unit = { _, _ -> },
) {
    // 事件流只启动一次;回调经 rememberUpdatedState 取最新版本,避免重启收集
    val currentOnNavigateRoute by rememberUpdatedState(onNavigateRoute)
    val currentOnNavigateStop by rememberUpdatedState(onNavigateStop)
    LaunchedEffect(Unit) {
        viewModel.events.collect { e ->
            when (e) {
                is SearchEvent.NavigateRoute -> currentOnNavigateRoute(e.site, e.route)
                is SearchEvent.NavigateStop -> currentOnNavigateStop(e.site, e.stop.id.raw)
            }
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editMode by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    // 历史清空后退出编辑态。
    LaunchedEffect(state.history.isEmpty()) {
        if (state.history.isEmpty()) editMode = false
    }
    val titleRes = if (state.hasSearched) R.string.search_results_title else R.string.search_title
    val browsedHeader = stringResource(R.string.search_recent_browsed)
    val resultCountText = stringResource(R.string.search_result_count, state.counts.total.toString())

    MochiLazyLargeTitleScaffold(
        modifier = modifier,
        title = stringResource(titleRes),
        searchBar = {
            // mergeDescendants:把内层输入域的 SetText 语义合到带 testTag 的容器上,
            // SearchScreenTest 的 performTextInput("search/input") 因此仍落在可编辑节点。
            // MochiSearchBar 自带前导放大镜,无尾随 mic/扫码入口(N4:不放假入口)。
            MochiSearchBar(
                query = state.query,
                onQueryChange = viewModel::onQueryChange,
                onSearch = { viewModel.onRetrySearch() },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search/input")
                    .semantics(mergeDescendants = true) {},
                placeholder = stringResource(R.string.search_hint),
            )
        },
        contentSpacing = ResultItemSpacing,
    ) {
        if (state.searching) {
            item(key = "search/loading", contentType = "loading") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MochiActivityIndicator()
                }
            }
        }
        if (!state.hasSearched) {
            searchInitialItems(
                state = state,
                viewModel = viewModel,
                editMode = editMode,
                expanded = expanded,
                onEditModeChange = { editMode = it },
                onExpandedChange = { expanded = it },
                browsedHeader = browsedHeader,
            )
        } else {
            searchResultItems(
                state = state,
                viewModel = viewModel,
                resultCountText = resultCountText,
            )
        }
    }
}

/** 初始态列表项(最近搜索 + 快捷筛选 + 最近浏览;LazyListScope 扩展,供 SearchScreen 组合)。 */
private fun LazyListScope.searchInitialItems(
    state: SearchUiState,
    viewModel: SearchViewModel,
    editMode: Boolean,
    expanded: Boolean,
    onEditModeChange: (Boolean) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
    browsedHeader: String,
) {
    // —— 初始态:最近搜索(设计稿「最近搜索 [清除]」) ——
    if (state.history.isNotEmpty()) {
        searchHistoryItems(
            state = state,
            viewModel = viewModel,
            editMode = editMode,
            expanded = expanded,
            onEditModeChange = onEditModeChange,
            onExpandedChange = onExpandedChange,
        )
    }
    // —— 初始态:快捷筛选标题(设计稿 166:64;结果态无此标题) ——
    item(key = "quick_filter_title") {
        Text(
            text = stringResource(R.string.search_quick_filter),
            style = MochiTheme.textStyles.titleMedium,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
    }
    // —— 初始态:居中紧凑分段(与结果态共用同一控件与状态) ——
    item(key = "filter") {
        CenteredSearchFilterSegment(
            selected = state.filter,
            onSelect = viewModel::onFilterChange,
        )
    }
    // —— 初始态:最近浏览(Q-d;无浏览记录整组不渲染) ——
    if (state.recentBrowsed.isNotEmpty()) {
        mochiListSection(
            key = "recent_browsed",
            header = browsedHeader,
        ) {
            rows(
                state.recentBrowsed,
                key = { "browsed:${it.entry.id}:${it.entry.kind.raw}:${it.entry.refId.orEmpty()}" },
                contentType = { "browsed" },
            ) { item ->
                RecentBrowseRow(
                    item = item,
                    // 行组件口径 (site, summary),VM 方法是 (summary, site?):显式转发
                    onRouteSelect = viewModel::onBrowseRouteSelected,
                    onStopSelect = viewModel::onBrowseStopSelected,
                )
            }
        }
    }
}

/** 最近搜索区(标题行 + chips;初始态专用,LazyListScope 扩展)。 */
private fun LazyListScope.searchHistoryItems(
    state: SearchUiState,
    viewModel: SearchViewModel,
    editMode: Boolean,
    expanded: Boolean,
    onEditModeChange: (Boolean) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
) {
    item(key = "history_header") {
        SearchHistoryHeader(
            state = SearchHistoryHeaderState(
                editMode = editMode,
                expanded = expanded,
                showExpand = state.history.size > 4,
            ),
            actions = SearchHistoryHeaderActions(
                onClearAll = {
                    viewModel.clearHistory()
                    onEditModeChange(false)
                },
                onDone = { onEditModeChange(false) },
                onToggleExpand = { onExpandedChange(!expanded) },
            ),
        )
    }
    item(key = "history_chips") {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            maxLines = if (expanded || editMode) 10 else 2,
        ) {
            state.history.fastForEach { entry ->
                HistoryChip(
                    entry = entry,
                    editMode = editMode,
                    onClick = {
                        when (entry.kind) {
                            HistoryKind.ROUTE -> entry.refId?.let { id ->
                                // 条目自带 site(P3);旧行 site=null → 主站点兜底
                                viewModel.onHistoryRouteSelected(
                                    RouteSummary(RouteId(id), entry.name),
                                    entry.site,
                                )
                            }

                            HistoryKind.STOP -> entry.refId?.let { id ->
                                viewModel.onHistoryStopSelected(
                                    StopSummary(StopId(id), entry.name),
                                    entry.site,
                                )
                            }

                            HistoryKind.QUERY -> viewModel.onQueryChange(entry.name)
                        }
                    },
                    onLongClick = { onEditModeChange(true) },
                    onDelete = { viewModel.deleteHistory(entry) },
                )
            }
        }
    }
}

/** 结果态列表项(居中分段 + 计数 + 错误/无结果/部分失败 + 无分组头混排卡片流;LazyListScope 扩展)。 */
private fun LazyListScope.searchResultItems(
    state: SearchUiState,
    viewModel: SearchViewModel,
    resultCountText: String,
) {
    // —— 结果态:居中紧凑分段(设计稿无「快捷筛选」标题) ——
    item(key = "filter") {
        CenteredSearchFilterSegment(
            selected = state.filter,
            onSelect = viewModel::onFilterChange,
        )
    }
    if (!state.searching) {
        item(key = "result_count") {
            Text(
                text = resultCountText,
                style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .testTag("search/count"),
            )
        }
    }
    // —— 结果态:错误/无结果/部分失败(N5 补齐渲染) ——
    if (state.error != null) {
        item(key = "error") {
            SearchErrorState(onRetry = viewModel::onRetrySearch)
        }
    } else if (state.showEmpty) {
        item(key = "empty") {
            SearchEmptyState(onRetry = viewModel::onRetrySearch)
        }
    } else {
        if (state.partialFailure) {
            item(key = "partial_failure") {
                SearchPartialFailureRow(onRetry = viewModel::onRetrySearch)
            }
        }
        // 线路/站点混排卡片流,无「线路」「站点」分组标题(设计稿 166:102)
        val visible = state.filteredResults
        items(
            items = visible,
            key = { item ->
                when (item) {
                    // key 含 site:不同后端的同 id 线路是不同结果,不可撞 key(docs §10.2)
                    is SearchResultItem.Route -> "route:${item.site}/:${item.summary.id.raw}"
                    is SearchResultItem.Stop -> "stop:${item.site}/:${item.summary.id.raw}"
                }
            },
            contentType = { item ->
                when (item) {
                    is SearchResultItem.Route -> "route"
                    is SearchResultItem.Stop -> "stop"
                }
            },
        ) { item ->
            SearchListItem(
                item = item,
                showSource = state.multiSource,
                onNavigateRoute = viewModel::onRouteSelected,
                onNavigateStop = viewModel::onStopSelected,
            )
        }
    }
}

/** 初始/结果两态共用的居中紧凑分段胶囊(不拉伸铺满;设计稿 166:64 / 166:102)。 */
@Composable
internal fun CenteredSearchFilterSegment(
    selected: SearchFilterKind,
    onSelect: (SearchFilterKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        SearchFilterSegment(
            selected = selected,
            onSelect = onSelect,
            modifier = Modifier.padding(vertical = 4.dp).testTag("search/filter"),
        )
    }
}

/** 「最近搜索」头部状态(真屏/预览共用)。 */
internal data class SearchHistoryHeaderState(
    val editMode: Boolean,
    val expanded: Boolean,
    val showExpand: Boolean,
)

/** 「最近搜索」头部交互(参数聚合为 action 小类)。 */
internal class SearchHistoryHeaderActions(
    val onClearAll: () -> Unit,
    val onDone: () -> Unit,
    val onToggleExpand: () -> Unit,
)

/**
 * 「最近搜索」标题行(真屏与预览共用):
 * 正常态右侧「清除」直接清空全部;超过 4 条时另给展开/收起;编辑态(长按 chip 进入)显示「清除」「完成」。
 */
@Composable
internal fun SearchHistoryHeader(
    state: SearchHistoryHeaderState,
    actions: SearchHistoryHeaderActions,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.search_history),
            style = MochiTheme.textStyles.titleMedium,
            modifier = Modifier.weight(1f),
        )
        if (!state.editMode && state.showExpand) {
            MochiButton(
                onClick = actions.onToggleExpand,
                style = MochiButtonStyle.Text,
                modifier = Modifier.testTag("search/history-expand"),
            ) {
                Text(
                    stringResource(
                        if (state.expanded) R.string.search_collapse else R.string.search_expand,
                    ),
                )
            }
        }
        if (state.editMode) {
            MochiButton(
                onClick = actions.onClearAll,
                style = MochiButtonStyle.Text,
                modifier = Modifier.testTag("search/history-clear"),
            ) {
                Text(stringResource(R.string.search_clear))
            }
            MochiButton(
                onClick = actions.onDone,
                style = MochiButtonStyle.Text,
                modifier = Modifier.testTag("search/history-done"),
            ) {
                Text(stringResource(R.string.search_done))
            }
        } else {
            MochiButton(
                onClick = actions.onClearAll,
                style = MochiButtonStyle.Text,
                modifier = Modifier.testTag("search/history-clear"),
            ) {
                Text(stringResource(R.string.search_clear))
            }
        }
    }
}

/**
 * 分段筛选控件(全部 / 线路 / 站点):初始态「快捷筛选」与结果态分段筛选共用同一控件与状态。
 * 初始态点选后由外层进入结果态(查询非空时)或直接作为筛选条件;本地过滤,不重查后端。
 */
@Composable
internal fun SearchFilterSegment(
    selected: SearchFilterKind,
    onSelect: (SearchFilterKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = listOf(
        MochiSegmentedItem(SearchFilterKind.ALL, stringResource(R.string.search_filter_all)),
        MochiSegmentedItem(SearchFilterKind.ROUTE, stringResource(DesignsystemR.string.search_kind_route)),
        MochiSegmentedItem(SearchFilterKind.STOP, stringResource(DesignsystemR.string.search_kind_stop)),
    ).toImmutableList()
    MochiSegmentedControl(
        selected = selected,
        onValueChange = onSelect,
        items = items,
        modifier = modifier,
    )
}

/** 「最近浏览」简条目行:名称 + 时间,可点跳对应线路/站点详情(带条目 site,与结果行同口径)。 */
@Composable
internal fun RecentBrowseRow(
    item: RecentBrowseItem,
    onRouteSelect: (RouteSummary, SiteId?) -> Unit,
    onStopSelect: (StopSummary, SiteId?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entry = item.entry
    val leadingIcon = if (entry.kind == HistoryKind.STOP) "location" else "trail-sign"
    val timeText = when (val w = item.whenLabel) {
        is BrowsedWhen.Today -> stringResource(R.string.search_browsed_today, w.hhmm)
        is BrowsedWhen.Yesterday -> stringResource(R.string.search_browsed_yesterday, w.hhmm)
        is BrowsedWhen.Date -> w.text
        null -> null
    }
    MochiListRow(
        title = entry.name,
        onClick = {
            // entry.site 为 null 是旧行:VM 侧按主站点兜底(与历史 chip 同口径),不猜测但不丢跳
            entry.refId?.let { id ->
                when (entry.kind) {
                    HistoryKind.ROUTE -> onRouteSelect(RouteSummary(RouteId(id), entry.name), entry.site)
                    HistoryKind.STOP -> onStopSelect(StopSummary(StopId(id), entry.name), entry.site)
                    HistoryKind.QUERY -> Unit
                }
            }
        },
        subtitle = timeText,
        leading = { MochiIonicon(name = leadingIcon) },
        leadingStyle = MochiListLeadingStyle.Symbol,
        chevron = true,
        modifier = modifier.testTag("search/browse"),
    )
}

/** 整页错误(States「网络异常」):error 非空且无结果时渲染,「重新加载」重查当前 query。 */
@Composable
internal fun SearchErrorState(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MochiEmptyState(
        title = stringResource(R.string.search_error_title),
        message = stringResource(R.string.search_error_message),
        icon = { MochiIonicon(name = "cloud-offline", modifier = Modifier.size(48.dp)) },
        action = {
            MochiButton(onClick = onRetry, modifier = Modifier.testTag("search/retry")) {
                Text(stringResource(R.string.search_reload))
            }
        },
        modifier = modifier.testTag("search/error"),
    )
}

/** 无结果(States「搜索无结果」):「重新搜索」触发重新搜索当前关键词。 */
@Composable
internal fun SearchEmptyState(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MochiEmptyState(
        title = stringResource(R.string.search_empty_title),
        message = stringResource(R.string.search_empty_message),
        icon = { MochiIonicon(name = "search", modifier = Modifier.size(48.dp)) },
        action = {
            MochiButton(onClick = onRetry, modifier = Modifier.testTag("search/retry")) {
                Text(stringResource(R.string.search_again))
            }
        },
        modifier = modifier.testTag("search/empty"),
    )
}

/** 部分失败提示行:有结果但某一路失败时置于结果区顶部,点击「重试」重查。 */
@Composable
internal fun SearchPartialFailureRow(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("search/partial-failure"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MochiIonicon(
            name = "alert-circle",
            modifier = Modifier.size(18.dp),
            tint = MochiTheme.colorScheme.error,
        )
        Text(
            text = stringResource(R.string.search_partial_failure),
            style = MochiTheme.textStyles.subhead,
            color = MochiTheme.colorScheme.error,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
        )
        MochiButton(onClick = onRetry, style = MochiButtonStyle.Text) {
            Text(stringResource(R.string.search_retry))
        }
    }
}

@Composable
internal fun SearchListItem(
    item: SearchResultItem,
    onNavigateRoute: (composedSite: SiteId, summary: RouteSummary) -> Unit,
    onNavigateStop: (composedSite: SiteId, summary: StopSummary) -> Unit,
    modifier: Modifier = Modifier,
    showSource: Boolean = false,
) {
    // 来源标签只在多来源时出现(单后端装载下是纯噪声)
    val sourceLabel = item.sourceLabel?.takeIf { showSource }
    when (item) {
        is SearchResultItem.Route -> SearchRouteResultCard(
            summary = item.summary,
            sourceLabel = sourceLabel,
            onClick = { onNavigateRoute(item.site, item.summary) },
            modifier = modifier,
        )

        is SearchResultItem.Stop -> SearchStopResultCard(
            summary = item.summary,
            sourceLabel = sourceLabel,
            onClick = { onNavigateStop(item.site, item.summary) },
            modifier = modifier,
        )
    }
}

/**
 * 搜索结果线路卡(设计稿 166:102 紧凑线路卡):复用设计系统 [RouteCard]。
 * 搜索数据只有 RouteSummary:方向取自 longName 区间尾段,到站行无实时数据时走「暂无实时」占位。
 */
@Composable
internal fun SearchRouteResultCard(
    summary: RouteSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
) {
    RouteCard(
        routeName = summary.name,
        headsign = searchRouteHeadsign(summary.longName),
        range = summary.longName,
        onClick = onClick,
        modifier = modifier.testTag("search/result"),
    ) {
        RouteArrivalRow(eta = null, stopsAway = null)
        if (sourceLabel != null) {
            Text(
                text = sourceLabel,
                style = MochiTheme.textStyles.labelSmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 搜索结果站点卡(设计稿 166:102):站名 + 线路 chips(StopSummary.routeIds)+ 站点徽标。
 * 无线路 chips 与徽标时退回站点类别词,避免出现只有站名的空壳卡片。
 */
@Composable
internal fun SearchStopResultCard(
    summary: StopSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
) {
    val routeNames = summary.routeIds.map { it.raw }.filter { it.isNotBlank() }.distinct()
    val badges = stopBadgeSpecs(summary)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MochiTheme.shapes.largeIncreased)
            .background(MochiDefaults.groupedContainer())
            .clickable(onClick = onClick)
            .padding(16.dp)
            .testTag("search/result"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = summary.name,
                style = MochiTheme.textStyles.navTitle,
                color = MochiTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (sourceLabel != null) {
                Text(
                    text = sourceLabel,
                    style = MochiTheme.textStyles.labelSmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (routeNames.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                routeNames.fastForEach { routeName -> RouteBadge(routeName = routeName) }
            }
        }
        if (badges.isNotEmpty()) {
            StopBadges(specs = badges)
        }
        if (routeNames.isEmpty() && badges.isEmpty()) {
            Text(
                text = stringResource(stopKindLabelRes(summary)),
                style = MochiTheme.textStyles.labelSmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 搜索结果线路卡的开往方向(纯函数):取 longName 区间分隔符后的尾段;
 * 无分隔符或尾段为空返回 null(RouteCard 只显示线号徽章)。
 */
internal fun searchRouteHeadsign(longName: String?): String? {
    val text = longName?.trim().orEmpty()
    if (text.isEmpty()) return null
    val parts = text.split('—', '–', '→', '～', '-')
    if (parts.size < 2) return null
    return parts.last().trim().takeIf { it.isNotEmpty() }
}

/** 车站与普通站点在结果卡用不同类别词(车站结果仍以既有 stop 导航进入)。 */
@androidx.annotation.StringRes
internal fun stopKindLabelRes(summary: StopSummary): Int =
    if (summary.locationType == StopLocationType.STATION) {
        DesignsystemR.string.search_kind_station
    } else {
        DesignsystemR.string.search_kind_stop
    }

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SearchListItemPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SearchListItem(
                    item = SearchResultItem.Route(
                        site = SiteId(BackendId("io.allbus.demo"), "034"),
                        summary = RouteSummary(
                            id = RouteId("B737"),
                            name = "B737",
                            longName = "科技园总站—世界之窗",
                        ),
                        sourceLabel = "上海",
                    ),
                    showSource = true,
                    onNavigateRoute = { _, _ -> },
                    onNavigateStop = { _, _ -> },
                )
                SearchListItem(
                    item = SearchResultItem.Stop(
                        site = SiteId(BackendId("io.allbus.demo"), "010"),
                        summary = StopSummary(
                            id = StopId("mock-stop"),
                            name = "科技园②站",
                            routeIds = listOf(RouteId("B737"), RouteId("M245"), RouteId("E19")),
                            platformCode = "A",
                            stopCode = "1001",
                            wheelchairBoarding = io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE,
                        ),
                        sourceLabel = "北京",
                    ),
                    showSource = true,
                    onNavigateRoute = { _, _ -> },
                    onNavigateStop = { _, _ -> },
                )
            }
        }
    }
}

/** 初始态整屏:标题「搜索」+ 搜索框 + 最近搜索 chips + 快捷筛选 + 最近浏览(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SearchInitialPreview() {
    AllBusTheme(isDynamicColor = false) {
        val recentBrowsedHeader = stringResource(R.string.search_recent_browsed)
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            SearchPreviewScaffold(
                title = stringResource(R.string.search_title),
                query = "",
            ) {
                val history = previewSearchHistory()
                item(key = "history-header") {
                    SearchHistoryHeader(
                        state = SearchHistoryHeaderState(
                            editMode = false,
                            expanded = false,
                            showExpand = history.size > 4,
                        ),
                        actions = SearchHistoryHeaderActions(
                            onClearAll = {},
                            onDone = {},
                            onToggleExpand = {},
                        ),
                    )
                }
                item(key = "history-chips") {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        history.fastForEach { entry ->
                            HistoryChip(entry = entry, editMode = false, onClick = {}, onLongClick = {}, onDelete = {})
                        }
                    }
                }
                item(key = "quick_filter_title") {
                    Text(
                        text = stringResource(R.string.search_quick_filter),
                        style = MochiTheme.textStyles.titleMedium,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                }
                item(key = "filter") {
                    CenteredSearchFilterSegment(selected = SearchFilterKind.ALL, onSelect = {})
                }
                mochiListSection(key = "recent_browsed", header = recentBrowsedHeader) {
                    rows(
                        previewRecentBrowsed(),
                        key = { "preview:${it.entry.id}" },
                        contentType = { "browsed" },
                    ) { item ->
                        RecentBrowseRow(item = item, onRouteSelect = { _, _ -> }, onStopSelect = { _, _ -> })
                    }
                }
            }
        }
    }
}

/** 结果态整屏:标题「搜索结果」+ 搜索框 + 居中分段 + 计数 + 无分组头混排卡片流(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SearchResultsPreview() {
    AllBusTheme(isDynamicColor = false) {
        val results = previewSearchResults()
        val resultCountText = stringResource(R.string.search_result_count, results.size.toString())
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            SearchPreviewScaffold(
                title = stringResource(R.string.search_results_title),
                query = "科技园",
            ) {
                item(key = "filter") {
                    CenteredSearchFilterSegment(selected = SearchFilterKind.ALL, onSelect = {})
                }
                item(key = "count") {
                    Text(
                        text = resultCountText,
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                }
                items(
                    items = results,
                    key = { item ->
                        when (item) {
                            is SearchResultItem.Route -> "route:${item.summary.id.raw}"
                            is SearchResultItem.Stop -> "stop:${item.summary.id.raw}"
                        }
                    },
                ) { item ->
                    SearchListItem(item = item, onNavigateRoute = { _, _ -> }, onNavigateStop = { _, _ -> })
                }
            }
        }
    }
}

/** 无结果整屏(States「搜索无结果」,浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SearchEmptyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            SearchPreviewScaffold(
                title = stringResource(R.string.search_results_title),
                query = "科技园",
            ) {
                item(key = "empty") { SearchEmptyState(onRetry = {}) }
            }
        }
    }
}

/** 整页错误整屏(States「网络异常」,浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SearchErrorPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            SearchPreviewScaffold(
                title = stringResource(R.string.search_results_title),
                query = "科技园",
            ) {
                item(key = "error") { SearchErrorState(onRetry = {}) }
            }
        }
    }
}

/** 整屏预览骨架:与真屏同一 [MochiLazyLargeTitleScaffold] + 搜索框(样本态驱动)。 */
@Composable
private fun SearchPreviewScaffold(
    title: String,
    query: String,
    content: LazyListScope.() -> Unit,
) {
    MochiLazyLargeTitleScaffold(
        title = title,
        searchBar = {
            MochiSearchBar(
                query = query,
                onQueryChange = {},
                onSearch = {},
                modifier = Modifier.fillMaxWidth(),
                placeholder = stringResource(R.string.search_hint),
            )
        },
        contentSpacing = ResultItemSpacing,
        content = content,
    )
}

private fun previewSearchHistory(): List<HistoryEntry> = listOf(
    HistoryEntry(id = 1, kind = HistoryKind.QUERY, refId = null, name = "科技园"),
    HistoryEntry(id = 2, kind = HistoryKind.STOP, refId = "s2", name = "深大地铁站"),
    HistoryEntry(id = 3, kind = HistoryKind.ROUTE, refId = "B737", name = "B737"),
)

private fun previewRecentBrowsed(): List<RecentBrowseItem> = listOf(
    RecentBrowseItem(
        entry = HistoryEntry(
            id = 1,
            kind = HistoryKind.ROUTE,
            refId = "B737",
            name = "B737",
            browsedAt = 1_700_000_000_000L,
        ),
        whenLabel = BrowsedWhen.Today("08:12"),
    ),
    RecentBrowseItem(
        entry = HistoryEntry(
            id = 2,
            kind = HistoryKind.STOP,
            refId = "s2",
            name = "科技园②站",
            browsedAt = 1_699_000_000_000L,
        ),
        whenLabel = BrowsedWhen.Date("12-15"),
    ),
)

private fun previewSearchResults(): List<SearchResultItem> {
    val site = SiteId(BackendId("io.allbus.demo"), "034")
    return listOf(
        SearchResultItem.Route(
            site = site,
            summary = RouteSummary(RouteId("B737"), "B737", "科技园总站—世界之窗"),
        ),
        SearchResultItem.Stop(
            site = site,
            summary = StopSummary(
                StopId("s1"),
                "科技园②站",
                routeIds = listOf(RouteId("B737"), RouteId("M245"), RouteId("E19")),
            ),
        ),
        SearchResultItem.Route(
            site = site,
            summary = RouteSummary(RouteId("M245"), "M245", "高新园—深大地铁站"),
        ),
        SearchResultItem.Stop(
            site = site,
            summary = StopSummary(StopId("s2"), "深大地铁站", routeIds = listOf(RouteId("M245"))),
        ),
        SearchResultItem.Route(
            site = site,
            summary = RouteSummary(RouteId("E19"), "E19", "科技园总站—高新园北"),
        ),
        SearchResultItem.Stop(
            site = site,
            summary = StopSummary(StopId("s3"), "高新园地铁站", routeIds = listOf(RouteId("E19"))),
        ),
    )
}

/**
 * 历史芯片:纯文字胶囊(设计稿 166:64,线路/站点不再加图标),编辑态带删除钮。
 * MochiChip 没有长按与行尾删除槽,按原型胶囊自绘;点击进详情、长按进编辑态。
 */
@Composable
internal fun HistoryChip(
    entry: HistoryEntry,
    editMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    Box(
        modifier = Modifier
            .background(MochiDefaults.groupedContainer(), MochiCapsule)
            // 点击/长按统一由外层 combinedClickable 处理;编辑态删除钮的可点击子节点优先消费自己的点击。
            .combinedClickable(
                onClick = { if (!editMode) onClick() },
                onLongClick = onLongClick,
            )
            .padding(
                start = 12.dp,
                end = if (editMode) 4.dp else 12.dp,
                top = 6.dp,
                bottom = 6.dp,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = entry.name,
                style = MochiTheme.textStyles.subhead,
                color = cs.onSurface,
                maxLines = 1,
            )
            if (editMode) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .combinedClickable(onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    MochiIonicon(name = "close", size = 14.dp, tint = cs.onSurfaceVariant)
                }
            }
        }
    }
}

// region Preview

/** 历史芯片:线路 / 站点 / 纯查询词(无图标),编辑态带删除钮。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HistoryChipPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HistoryChip(
                    entry = HistoryEntry(kind = HistoryKind.ROUTE, refId = "1", name = "1路"),
                    editMode = false,
                    onClick = {},
                    onLongClick = {},
                    onDelete = {},
                )
                HistoryChip(
                    entry = HistoryEntry(kind = HistoryKind.STOP, refId = "s1", name = "中心站"),
                    editMode = false,
                    onClick = {},
                    onLongClick = {},
                    onDelete = {},
                )
                HistoryChip(
                    entry = HistoryEntry(kind = HistoryKind.QUERY, refId = null, name = "人民广场"),
                    editMode = true,
                    onClick = {},
                    onLongClick = {},
                    onDelete = {},
                )
            }
        }
    }
}

// endregion
