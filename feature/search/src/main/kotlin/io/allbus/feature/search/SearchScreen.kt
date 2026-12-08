package io.allbus.feature.search

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.backend.BackendId
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.R as DesignsystemR
import io.allbus.core.designsystem.semantic.StopBadges
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopLocationType
import io.allbus.core.model.StopSummary
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiTheme

/** 分组卡/历史区间距(§5.1 间距节奏;LazyColumn spacedBy 的值须同步给 mochiListSection)。 */
private val ResultItemSpacing = 12.dp

/**
 * 搜索屏:防抖过滤目录 + 搜索历史(docs/architecture.md §12);统一顶栏(Scaffold 移入屏内)。
 * 液态玻璃迁移(§四 #18):MochiSearchBar + MochiActivityIndicator;结果按线路/站点
 * mochiListSection 分组成卡,不再每行套卡(application-integration.md:83 反例)。
 */
@Suppress("LongMethod") // 屏级组合:顶部搜索框 + 历史区 + 结果列表,拆分反而割裂状态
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
    // 历史清空后退出编辑态:同步写,走 SideEffect 即可(无需协程)。
    SideEffect(state.history.isEmpty()) {
        if (state.history.isEmpty()) editMode = false
    }

    AppScaffold(modifier = modifier, title = stringResource(R.string.search_title)) {
        Column(Modifier.fillMaxSize()) {
            // mergeDescendants:把内层输入域的 SetText 语义合到带 testTag 的容器上,
            // SearchScreenTest 的 performTextInput("search/input") 因此仍落在可编辑节点。
            MochiSearchBar(
                query = state.query,
                onQueryChange = viewModel::onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("search/input")
                    .semantics(mergeDescendants = true) {},
                placeholder = stringResource(R.string.search_hint),
            )
            if (state.searching) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MochiActivityIndicator()
                }
            }
            var expanded by rememberSaveable { mutableStateOf(false) }
            // mochiListSection 非组合上下文,header 字符串先在外面解析
            val routesHeader = stringResource(DesignsystemR.string.search_kind_route)
            val stopsHeader = stringResource(DesignsystemR.string.search_kind_stop)
            // 结果分组(线路/站点):SearchViewModel 本就先线路后站点地发,分组不改变顺序语义
            val routes = remember(state.results) { state.results.filterIsInstance<SearchResultItem.Route>() }
            val stops = remember(state.results) { state.results.filterIsInstance<SearchResultItem.Stop>() }
            CompositionLocalProvider(LocalMochiListItemSpacing provides ResultItemSpacing) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(ResultItemSpacing),
                ) {
                    if (state.query.isEmpty()) {
                        if (state.history.isNotEmpty()) {
                            item(key = "history_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.search_history),
                                        style = MochiTheme.textStyles.titleMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (editMode) {
                                        MochiButton(onClick = {
                                            viewModel.clearHistory()
                                            editMode = false
                                        }, style = MochiButtonStyle.Text) {
                                            Text(stringResource(R.string.search_delete_all))
                                        }
                                        MochiButton(onClick = { editMode = false }, style = MochiButtonStyle.Text) {
                                            Text(stringResource(R.string.search_done))
                                        }
                                    } else {
                                        if (state.history.size > 4) {
                                            MochiButton(
                                                onClick = { expanded = !expanded },
                                                style = MochiButtonStyle.Text,
                                            ) {
                                                Text(
                                                    stringResource(
                                                        if (expanded) R.string.search_collapse else R.string.search_expand,
                                                    ),
                                                )
                                            }
                                        }
                                        MochiIconButton(
                                            onClick = { editMode = true },
                                            style = MochiButtonStyle.Text,
                                            size = 40.dp,
                                        ) {
                                            MochiIonicon(
                                                name = "trash",
                                                contentDescription = stringResource(R.string.search_delete_all),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            item(key = "history_chips") {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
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
                                            onLongClick = { editMode = true },
                                            onDelete = { viewModel.deleteHistory(entry) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // 结果分组:上面已按 results 记忆,避免每次重组两次 filterIsInstance
                    if (routes.isNotEmpty()) {
                        mochiListSection(
                            key = "routes",
                            header = routesHeader,
                        ) {
                            rows(
                                routes,
                                // key 含 site:不同后端的同 id 线路是不同结果,不可撞 key(docs §10.2)
                                key = { "route:${it.site}/:${it.summary.id.raw}" },
                                contentType = { "route" },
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
                    if (stops.isNotEmpty()) {
                        mochiListSection(
                            key = "stops",
                            header = stopsHeader,
                        ) {
                            rows(
                                stops,
                                key = { "stop:${it.site}/:${it.summary.id.raw}" },
                                contentType = { "stop" },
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
                }
            }
        }
    }
}

@Composable
internal fun SearchListItem(
    item: SearchResultItem,
    onNavigateRoute: (composedSite: io.allbus.core.data.SiteId, summary: RouteSummary) -> Unit,
    onNavigateStop: (composedSite: io.allbus.core.data.SiteId, summary: StopSummary) -> Unit,
    modifier: Modifier = Modifier,
    showSource: Boolean = false,
) {
    // 来源标签只在多来源时出现(单后端装载下是纯噪声):「上海 · 线路」的姿态
    val sourceSuffix = item.sourceLabel?.takeIf { showSource }
    when (item) {
        is SearchResultItem.Route -> SearchResultRow(
            title = item.summary.name,
            subtitle = listOfNotNull(
                item.summary.longName,
                sourceSuffix,
            ).ifEmpty { listOf(stringResource(DesignsystemR.string.search_kind_route)) }.joinToString(" · "),
            leading = { MochiIonicon(name = "trail-sign") },
            onClick = { onNavigateRoute(item.site, item.summary) },
            modifier = modifier,
        )

        is SearchResultItem.Stop -> SearchResultRow(
            title = item.summary.name,
            subtitle = listOfNotNull(
                stringResource(stopKindLabelRes(item.summary)),
                sourceSuffix,
            ).joinToString(" · "),
            leading = { MochiIonicon(name = "location") },
            onClick = { onNavigateStop(item.site, item.summary) },
            badges = item.summary,
            modifier = modifier,
        )
    }
}

/** 车站与普通站点在结果行用不同类别词(车站结果仍以既有 stop 导航进入)。 */
@androidx.annotation.StringRes
internal fun stopKindLabelRes(summary: StopSummary): Int =
    if (summary.locationType == StopLocationType.STATION) {
        DesignsystemR.string.search_kind_station
    } else {
        DesignsystemR.string.search_kind_stop
    }

/** 结果行:MochiListRow 符号图标行首(iOS 26 度量),行尾自带「›」。 */
@Composable
private fun SearchResultRow(
    title: String,
    subtitle: String,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badges: StopSummary? = null,
) {
    MochiListRow(
        title = title,
        onClick = onClick,
        subtitle = subtitle.takeIf { it.isNotBlank() },
        leading = leading,
        leadingStyle = MochiListLeadingStyle.Symbol,
        chevron = true,
        status = if (badges != null) {
            { StopBadges(badges) }
        } else {
            null
        },
        modifier = modifier.testTag("search/result"),
    )
}

@Preview
@Composable
private fun SearchListItemPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchListItem(
                    item = SearchResultItem.Route(
                        site = SiteId(BackendId("io.allbus.demo"), "034"),
                        summary = RouteSummary(
                            id = RouteId("mock-route"),
                            name = "1路",
                            longName = "火车站—科技园",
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
                            name = "人民广场",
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

/**
 * 历史芯片:线路/站点/纯查询词(无图标),编辑态带删除钮。
 * MochiChip 没有长按与行尾删除槽,按原型胶囊自绘(MochiSearchBar 输入胶囊同款配色);
 * 点击进详情、长按进编辑态的交互语义与迁移前一致。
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
            .background(cs.onSurface.copy(alpha = 0.08f), MochiCapsule)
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
            when (entry.kind) {
                HistoryKind.ROUTE ->
                    MochiIonicon(name = "star", size = 14.dp, tint = cs.onSurfaceVariant)

                HistoryKind.STOP ->
                    MochiIonicon(name = "information-circle", size = 14.dp, tint = cs.onSurfaceVariant)

                HistoryKind.QUERY -> Unit
            }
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
