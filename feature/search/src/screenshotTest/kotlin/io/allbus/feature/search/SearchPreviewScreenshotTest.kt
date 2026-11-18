package io.allbus.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary

/**
 * 搜索屏 Preview 金标准(Compose Preview Screenshot Testing,host-side 渲染,无需设备)。
 * reference 由 updateDebugScreenshotTest 生成于 src/screenshotTestDebug/reference,
 * validateDebugScreenshotTest 比对;用法与更新原则见 docs/screenshot-testing.md。
 */
@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchListItemsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SearchListItem(
                    item = SearchResultItem.Route(
                        RouteSummary(
                            id = RouteId("mock-route"),
                            name = "1路",
                            longName = "火车站—科技园",
                        ),
                    ),
                    onNavigateRoute = {},
                    onNavigateStop = {},
                )
                SearchListItem(
                    item = SearchResultItem.Stop(
                        StopSummary(id = StopId("mock-stop"), name = "人民广场"),
                    ),
                    onNavigateRoute = {},
                    onNavigateStop = {},
                )
            }
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchListItemsPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SearchListItem(
                    item = SearchResultItem.Route(
                        RouteSummary(
                            id = RouteId("mock-route"),
                            name = "1路",
                            longName = "火车站—科技园",
                        ),
                    ),
                    onNavigateRoute = {},
                    onNavigateStop = {},
                )
                SearchListItem(
                    item = SearchResultItem.Stop(
                        StopSummary(id = StopId("mock-stop"), name = "人民广场"),
                    ),
                    onNavigateRoute = {},
                    onNavigateStop = {},
                )
            }
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchHistoryChipsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            FlowRow(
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
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun SearchHistoryChipsPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            FlowRow(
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
    }
}
