package io.allbus.core.component.layout

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 同 key 的列表行 / panel 标题 ↔ 详情页的共享 bounds 导航动画(docs/architecture.md §12)。
 * 三个参数任一为 null(预览/测试/未接 SharedTransitionLayout)时原样返回,调用点零分支。
 */
@Composable
fun Modifier.sharedCardBounds(
    key: String?,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
): Modifier {
    if (key == null || sharedTransitionScope == null || animatedVisibilityScope == null) return this
    return with(sharedTransitionScope) {
        this@sharedCardBounds.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = animatedVisibilityScope,
        )
    }
}
