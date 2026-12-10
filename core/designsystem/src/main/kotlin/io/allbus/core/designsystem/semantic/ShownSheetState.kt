package io.allbus.core.designsystem.semantic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.rememberMochiSheetState

/**
 * 组合即出面板的弹层状态:mochi 0.3.0 的 [MochiSheetState.requested] 默认 false,
 * 每个 [ui.feice.mochi.basic.MochiSheet] 调用点都必须显式 show —— 此前该 workaround
 * 以「remember + LaunchedEffect(Unit) show()」复制在 4 个弹层壳里,统一收口到本助手。
 *
 * 语义:状态进入组合即请求展示(延时/手动出面板的场景仍用裸 rememberMochiSheetState)。
 */
@Composable
fun rememberShownMochiSheetState(
    detents: List<MochiSheetDetent> = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
): MochiSheetState {
    val state = rememberMochiSheetState(detents = detents)
    LaunchedEffect(state) { state.show() }
    return state
}
