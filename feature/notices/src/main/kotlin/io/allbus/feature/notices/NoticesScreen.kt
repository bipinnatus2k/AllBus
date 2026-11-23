package io.allbus.feature.notices

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.model.TransitError
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.theme.MochiTheme

/**
 * 公告屏:Paging3 列表;统一顶栏(Scaffold 移入屏内)。
 * 公告卡 M3 Card → MochiGlassSurface 玻璃卡(docs/liquid-glass-migration.md §四#12、§3.3):
 * 玻璃开 = Regular 玻璃卡(backdrop 取 LocalMochiBackdrop.current 默认值),玻璃关 = 分组卡底纯色;
 * 圆角取原型容器档 28dp(§2.5:--r-panel → extraLarge)。
 */
@Composable
fun NoticesScreen(
    viewModel: NoticesViewModel,
    modifier: Modifier = Modifier,
) {
    val items = viewModel.notices.collectAsLazyPagingItems()
    AppScaffold(modifier = modifier, title = stringResource(R.string.notices_title)) {
        Column(Modifier.fillMaxSize()) {
            when (val error = items.loadState.refresh) {
                is androidx.paging.LoadState.Error -> Text(
                    errorText((error.error as? TransitError) ?: TransitError.Network()),
                    color = MochiTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
                androidx.paging.LoadState.Loading -> Text(
                    stringResource(R.string.notices_loading),
                    modifier = Modifier.padding(16.dp),
                )
                else -> Unit
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(
                    count = items.itemCount,
                    key = items.itemKey { it.id },
                    contentType = items.itemContentType { "notice" },
                ) { index ->
                    val notice = items[index] ?: return@items
                    MochiGlassSurface(
                        material = MochiTheme.materials.bar,
                        backdrop = LocalMochiBackdrop.current,
                        cornerRadius = 28.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("notice/${notice.id}"),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(
                                (if (notice.pinned) "📌 " else "") + notice.title,
                                style = MochiTheme.textStyles.titleMedium,
                            )
                            Text(
                                notice.body,
                                style = MochiTheme.textStyles.bodyMedium,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
