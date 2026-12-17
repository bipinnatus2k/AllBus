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
 * WebView 安全(工单 19):[MochiTheme.materials] 无玻璃(`anyGlass == false`,默认关)时
 * [content] 不包 [Modifier.mochiBackdropSource]——不录整页给玻璃取样,页面里若有 WebView
 * (地图页)就不会被录进离屏层(Vulkan 设备会崩渲染线程)。根 backdrop 对象仍建、仍经
 * [LocalMochiBackdrop] 提供:false → true 切换时无需重建;但任何玻璃组件实际取样到该来源
 * 前必须先过 [MochiTheme.materials] 门控(坏掉的组合见 [AllBusNavHost] 的 windowGlass 说明)。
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
        // anyGlass == false(默认关)时不登记来源:不录整页,WebView 安全(见上方 KDoc)。
        val sourceModifier = if (MochiTheme.materials.anyGlass) Modifier.mochiBackdropSource(backdrop) else Modifier
        Box(modifier) {
            Box(modifier = sourceModifier) {
                content()
            }
            glassLayer()
        }
    }
}
