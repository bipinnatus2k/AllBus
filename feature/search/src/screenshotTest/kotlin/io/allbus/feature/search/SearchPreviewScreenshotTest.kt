package io.allbus.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import io.allbus.core.backend.BackendId
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/** 结果卡片金标准:线路 RouteCard + 站点线路 chips 卡(设计稿 166:102 无分组头混排流)。 */
@Composable
private fun SearchResultRows() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchListItem(
            item = SearchResultItem.Route(
                site = SiteId.of("mock")!!,
                summary = RouteSummary(
                    id = RouteId("B737"),
                    name = "B737",
                    longName = "科技园总站—世界之窗",
                ),
            ),
            onNavigateRoute = { _, _ -> },
            onNavigateStop = { _, _ -> },
        )
        SearchListItem(
            item = SearchResultItem.Stop(
                site = SiteId.of("mock")!!,
                summary = StopSummary(
                    id = StopId("mock-stop"),
                    name = "科技园②站",
                    routeIds = listOf(RouteId("B737"), RouteId("M245"), RouteId("E19")),
                ),
            ),
            onNavigateRoute = { _, _ -> },
            onNavigateStop = { _, _ -> },
        )
    }
}

/** 迁移后的历史芯片金标准:胶囊芯片 + 编辑态删除钮。 */
@Composable
private fun SearchHistoryChips() {
    FlowRow(
        modifier = Modifier.padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        HistoryChip(
            entry = HistoryEntry(kind = HistoryKind.ROUTE, refId = "mock-route", name = "1路"),
            editMode = false,
            onClick = {},
            onLongClick = {},
            onDelete = {},
        )
        HistoryChip(
            entry = HistoryEntry(kind = HistoryKind.STOP, refId = "mock-stop", name = "人民广场"),
            editMode = false,
            onClick = {},
            onLongClick = {},
            onDelete = {},
        )
        HistoryChip(
            entry = HistoryEntry(kind = HistoryKind.QUERY, refId = null, name = "火车站"),
            editMode = true,
            onClick = {},
            onLongClick = {},
            onDelete = {},
        )
    }
}

/** 初始态金标准:最近搜索(纯文字胶囊+清除)+ 快捷筛选标题与居中分段 + 最近浏览组(浅/深)。 */
@Composable
private fun SearchInitialContent() {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SearchHistoryHeader(
            state = SearchHistoryHeaderState(editMode = false, expanded = false, showExpand = false),
            actions = SearchHistoryHeaderActions(onClearAll = {}, onDone = {}, onToggleExpand = {}),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HistoryChip(
                entry = HistoryEntry(kind = HistoryKind.ROUTE, refId = "B737", name = "B737"),
                editMode = false,
                onClick = {},
                onLongClick = {},
                onDelete = {},
            )
            HistoryChip(
                entry = HistoryEntry(kind = HistoryKind.STOP, refId = "s1", name = "科技园②站"),
                editMode = false,
                onClick = {},
                onLongClick = {},
                onDelete = {},
            )
        }
        Text(
            text = stringResource(R.string.search_quick_filter),
            style = MochiTheme.textStyles.titleMedium,
        )
        CenteredSearchFilterSegment(selected = SearchFilterKind.ALL, onSelect = {})
        val browsedSite = SiteId.of("mock")!!
        MochiListSection(header = stringResource(R.string.search_recent_browsed)) {
            RecentBrowseRow(
                item = RecentBrowseItem(
                    entry = HistoryEntry(
                        id = 1,
                        kind = HistoryKind.ROUTE,
                        refId = "mock-route",
                        name = "B737",
                        site = browsedSite,
                        browsedAt = 1_700_000_000_000L,
                    ),
                    whenLabel = BrowsedWhen.Today("08:12"),
                ),
                onRouteSelect = { _, _ -> },
                onStopSelect = { _, _ -> },
            )
            RecentBrowseRow(
                item = RecentBrowseItem(
                    entry = HistoryEntry(
                        id = 2,
                        kind = HistoryKind.STOP,
                        refId = "mock-stop",
                        name = "科技园②站",
                        site = browsedSite,
                        browsedAt = 1_699_000_000_000L,
                    ),
                    whenLabel = BrowsedWhen.Date("12-15"),
                ),
                onRouteSelect = { _, _ -> },
                onStopSelect = { _, _ -> },
            )
        }
    }
}

/** 结果态金标准:居中分段 + 计数 + 无分组头混排卡片流(浅/深)。 */
@Composable
private fun SearchResultsContent() {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CenteredSearchFilterSegment(selected = SearchFilterKind.ALL, onSelect = {})
        Text(
            text = stringResource(R.string.search_result_count, "6"),
            style = MochiTheme.textStyles.subhead,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        SearchListItem(
            item = SearchResultItem.Route(
                site = SiteId(BackendId("io.allbus.demo"), "034"),
                summary = RouteSummary(
                    id = RouteId("B737"),
                    name = "B737",
                    longName = "科技园总站—世界之窗",
                ),
            ),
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
                ),
            ),
            onNavigateRoute = { _, _ -> },
            onNavigateStop = { _, _ -> },
        )
    }
}

/**
 * 搜索屏 Preview 金标准(Compose Preview Screenshot Testing,host-side 渲染,无需设备)。
 * reference 由 updateDebugScreenshotTest 生成于 src/screenshotTestDebug/reference,
 * validateDebugScreenshotTest 比对;用法与更新原则见 docs/screenshot-testing.md。
 * 结果卡为独立 RouteCard/站点卡,无分组头;JVM 渲染下玻璃按 fallback 纯色呈现属预期(§七.1)。
 */
@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchListItemsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SearchResultRows()
            }
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchListItemsPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SearchResultRows()
            }
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchHistoryChipsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchHistoryChips()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchHistoryChipsPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchHistoryChips()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchInitialPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchInitialContent()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchInitialPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchInitialContent()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchResultsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchResultsContent()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchResultsPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchResultsContent()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchEmptyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchEmptyState(onRetry = {})
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchEmptyPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchEmptyState(onRetry = {})
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchErrorPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchErrorState(onRetry = {})
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchErrorPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            SearchErrorState(onRetry = {})
        }
    }
}
