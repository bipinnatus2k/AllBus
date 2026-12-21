package io.allbus.core.component.layout

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 屏幕脚手架(docs/liquid-glass-migration.md §四 #2、§3.2.4):
 * 玻璃紧凑顶栏([MochiTitleBar]) + **非滚动**内容层。正文自己负责滚动
 * (LazyColumn/fillMaxSize),不会与外层 scroll 冲突;状态栏与顶栏高度、导航栏/底部 dock
 * 留白由本组件统一让出。
 *
 * 顶栏玻璃接线(§3.4):栏按钮玻璃开时才建懒录 backdrop(rememberMochiBarBackdrop),
 * 正文经 mochiBackdropSource 录给它,顶栏经 MochiTitleBar 的 backdrop 参数消费——
 * 玻璃关时 backdrop 为 null,零额外录制成本。
 *
 * 公开签名仅保留 title/navigationIcon/actions/content;调用方不再接收 PaddingValues。
 */
@Composable
fun AppScaffold(
    modifier: Modifier = Modifier,
    title: String = "",
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val background = MochiTheme.colorScheme.background
    val backdrop = rememberMochiBarBackdrop(background)
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .mochiBackdropSource(backdrop)
                .statusBarsPadding()
                .padding(top = MochiTitleBarDefaults.Height)
                .padding(bottom = MochiTabScaffoldDefaults.contentBottomPadding()),
        ) {
            content()
        }
        MochiTitleBar(
            title = title,
            modifier = Modifier.align(Alignment.TopCenter),
            navigationIcon = navigationIcon,
            actions = actions,
            background = background,
            backdrop = backdrop,
        )
    }
}

// region Preview

/** 脚手架:玻璃顶栏(返回/收藏) + 正文。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AppScaffoldPreview() {
    AllBusTheme(isDynamicColor = false) {
        AppScaffold(
            modifier = Modifier.fillMaxWidth(),
            title = "线路详情",
            navigationIcon = {
                MochiBarIconButton(onClick = {}) {
                    MochiIonicon(name = "arrow-back", contentDescription = null)
                }
            },
            actions = {
                MochiBarIconButton(onClick = {}) {
                    MochiIonicon(name = "heart", contentDescription = null)
                }
            },
        ) {
            Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
                Text(
                    text = "内容区",
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

// endregion
