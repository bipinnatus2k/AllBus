package io.allbus.core.component.text

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.LocalTextStyle
import ui.feice.mochi.theme.MochiTheme

@Suppress("DEPRECATION")
@Composable
fun CopiableText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
) {
    val clipboardManager = LocalClipboardManager.current
    Text(
        text = text,
        modifier = modifier.clickable {
            clipboardManager.setText(AnnotatedString(text))
        },
        color = color,
        style = style,
    )
}

/** 复制文本:点击整段文本写入系统剪贴板。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CopiableTextPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            CopiableText(
                text = "点击复制:GTFS-RT feed https://example.gov/gtfs-rt",
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
