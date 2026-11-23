package io.allbus.core.component.text

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.component.R
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.theme.MochiTheme

/**
 * AllBus 搜索壳(docs/liquid-glass-migration.md §四 #6):内部为 mochi 的 [MochiSearchBar]
 * (iOS 搜索胶囊,玻璃语境下输入胶囊画玻璃,玻璃关时为实心胶囊),签名与原 QuarkTextField 完全兼容,
 * feature 无需改动调用点。placeholder 文案由调用方传资源(现 SearchScreen 传 R.string.search_hint),
 * 取消钮文案走本模块资源(§四 #6「placeholder/cancel 文案走资源」)。
 */
@Composable
fun QuarkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholderText: String = "Search...",
) {
    MochiSearchBar(
        query = value,
        onQueryChange = onValueChange,
        modifier = modifier,
        placeholder = placeholderText,
        cancelText = stringResource(R.string.component_search_cancel),
        onSearch = {},
        // 清空 + 收键盘已由 MochiSearchBar 的取消钮内部处理,这里无需额外动作
        onCancel = {},
    )
}

/** 搜索壳预览:浅/深双态(仓库惯例 81fea35),玻璃关形态(iOS 搜索胶囊实心)。 */
@Preview(showBackground = true, name = "搜索胶囊 - 浅色")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "搜索胶囊 - 深色")
@Composable
private fun QuarkTextFieldPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.padding(16.dp).background(MochiTheme.colorScheme.background)) {
            var keyword by remember { mutableStateOf("") }
            QuarkTextField(
                value = keyword,
                onValueChange = {
                    keyword = it
                },
            )
        }
    }
}
