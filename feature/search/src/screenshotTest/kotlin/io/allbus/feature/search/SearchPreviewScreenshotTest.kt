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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.theme.MochiTheme

/** 迁移后的结果行金标准:两行结果落一张 MochiListCard 分组卡(§四 #18 新形态)。 */
@Composable
private fun SearchResultRows() {
    Column {
        SearchListItem(
            item = SearchResultItem.Route(
                site = SiteId.of("mock")!!,
                summary = RouteSummary(
                    id = RouteId("mock-route"),
                    name = "1路",
                    longName = "火车站—科技园",
                ),
            ),
            onNavigateRoute = { _, _ -> },
            onNavigateStop = { _, _ -> },
        )
        SearchListItem(
            item = SearchResultItem.Stop(
                site = SiteId.of("mock")!!,
                summary = StopSummary(id = StopId("mock-stop"), name = "人民广场"),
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

/**
 * 搜索屏 Preview 金标准(Compose Preview Screenshot Testing,host-side 渲染,无需设备)。
 * reference 由 updateDebugScreenshotTest 生成于 src/screenshotTestDebug/reference,
 * validateDebugScreenshotTest 比对;用法与更新原则见 docs/screenshot-testing.md。
 * 液态玻璃迁移后结果行在 MochiListCard 分组卡内;JVM 渲染下玻璃按 fallback 纯色呈现属预期(§七.1)。
 */
@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchListItemsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MochiListCard(Modifier.fillMaxWidth()) {
                    SearchResultRows()
                }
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
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MochiListCard(Modifier.fillMaxWidth()) {
                    SearchResultRows()
                }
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
