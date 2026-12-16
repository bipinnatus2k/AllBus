package io.allbus.feature.alert

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.theme.MochiTheme

/**
 * 通勤任务页 Preview 金标准(Compose Preview Screenshot Testing,host-side 渲染,无需设备)。
 * reference 由 updateDebugScreenshotTest 生成于 src/screenshotTestDebug/reference,
 * validateDebugScreenshotTest 比对;用法与更新原则见 docs/screenshot-testing.md。
 * 四个 @Preview(浅/深 × 列表/空态 + 编辑态以列表/编辑各一张计)覆盖工单 14 的 Preview 要求。
 */
@PreviewTest
@Preview(showBackground = true)
@Composable
private fun CommuteTasksListPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CommuteTasksContent(tasks = previewCommuteTasks())
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun CommuteTasksListPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CommuteTasksContent(tasks = previewCommuteTasks())
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun CommuteTasksEmptyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CommuteTasksContent(tasks = emptyList())
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun CommuteTasksEmptyPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CommuteTasksContent(tasks = emptyList())
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun CommuteTaskEditPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CommuteTaskEditContentPreview(
                draft = CommuteTaskDraft.fromTask(previewCommuteTasks().first()),
                favoriteRoutes = previewFavoriteRoutes(),
            )
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun CommuteTaskEditPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CommuteTaskEditContentPreview(
                draft = CommuteTaskDraft.fromTask(previewCommuteTasks().first()),
                favoriteRoutes = previewFavoriteRoutes(),
            )
        }
    }
}
