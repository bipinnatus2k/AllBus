package io.allbus.feature.alert

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import io.allbus.core.alerting.AlightAlertStatus
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.theme.MochiTheme

/**
 * 下车提醒页 Preview 金标准(Compose Preview Screenshot Testing,host-side 渲染,无需设备)。
 * reference 由 updateDebugScreenshotTest 生成于 src/screenshotTestDebug/reference,
 * validateDebugScreenshotTest 比对;覆盖工单 13 要求的创建态 / 进行中 / 已结束(浅/深)。
 */
@PreviewTest
@Preview(showBackground = true)
@Composable
private fun AlightAlertCreatePreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AlightCreateContent(state = previewAlightCreateState())
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun AlightAlertCreatePreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AlightCreateContent(state = previewAlightCreateState())
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun AlightAlertActivePreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AlightTripContent(alert = previewAlightAlert(), hint = AlightHint.Both(3, 8))
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun AlightAlertActivePreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AlightTripContent(alert = previewAlightAlert(), hint = AlightHint.Both(3, 8))
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun AlightAlertFinishedPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AlightTripContent(
                alert = previewAlightAlert(status = AlightAlertStatus.FINISHED),
                hint = AlightHint.Waiting,
            )
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun AlightAlertFinishedPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AlightTripContent(
                alert = previewAlightAlert(status = AlightAlertStatus.FINISHED),
                hint = AlightHint.Waiting,
            )
        }
    }
}
