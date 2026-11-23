package io.allbus.core.designsystem.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.theme.MochiTheme

/**
 * 根级液态玻璃 backdrop 布线(docs/liquid-glass-migration.md §3.2,全 App 唯一来源):
 * 建 [rememberMochiBackdrop](录制底色 = 页面底色,否则模糊露底)并以 [LocalMochiBackdrop] 提供全树,
 * 输出两个兄弟槽位:`content` 是玻璃取样来源层(页面正文,经 [Modifier.mochiBackdropSource] 登记);
 * `glassLayer` 是画在来源之外的玻璃层槽(dock/浮动栏等浮在内容上的玻璃画这里)。
 *
 * 契约(§3.3):所有玻璃组件一律 `backdrop = LocalMochiBackdrop.current`(或省略让组件默认取值),
 * 禁止在任何 feature/组件内部再建第二个 rememberMochiBackdrop;玻璃不能画进来源层(会取样到自己),
 * 所以浮在正文上的玻璃必须落 [glassLayer] 槽或来源层之外的兄弟位置。
 *
 * 用法(app 根级):`AllBusTheme { AllBusGlassBackdrop { AllBusNavHost() } }`
 */
@Composable
fun AllBusGlassBackdrop(
    modifier: Modifier = Modifier,
    glassLayer: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    // 录制底色 = 页面底色(MochiColorScheme 的 background 槽,即 AceBus --bg-2):
    // 与 §3.2.4 的屏幕透明化、AllBusLightField 基色三方一致,玻璃模糊才不会露底。
    val pageColor = if (MochiTheme.colorScheme.isDark) DarkPage else LightPage
    val backdrop: MochiBackdrop = rememberMochiBackdrop(background = pageColor)
    CompositionLocalProvider(LocalMochiBackdrop provides backdrop) {
        Box(modifier) {
            Box(modifier = Modifier.mochiBackdropSource(backdrop)) {
                content()
            }
            glassLayer()
        }
    }
}
