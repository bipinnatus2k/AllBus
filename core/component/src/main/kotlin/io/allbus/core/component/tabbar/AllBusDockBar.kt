package io.allbus.core.component.tabbar

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import ui.feice.mochi.basic.MochiTabBar
import ui.feice.mochi.basic.MochiTabBarScrollBehavior
import ui.feice.mochi.basic.MochiTabItem

/**
 * 液态玻璃 dock 的避让常量(docs/liquid-glass-migration.md §四 #1 / §5.1)。
 *
 * dock 本体是 mochi 的 [MochiTabBar](iOS 26 浮起胶囊标签栏):玻璃开时整条是玻璃胶囊——材质默认取主题
 * `MochiTheme.materials.bar`(玻璃开关随主题,不写死),背景取样默认 `LocalMochiBackdrop.current`,
 * 即组件默认值,不要在调用方再写死;玻璃关时(或 JVM/Robolectric 无 AGSL 的环境)按材质 fallback
 * 画纯色胶囊,即规范 §7.1 的降级形态。4 个 Tab 全部作为普通 item(含搜索),不使用 search/accessory
 * 槽位改导航语义;`onReselect` 固定 null(保持 AllBus 现行为,不接「再点一次回顶部」)。
 *
 * 滚动隐藏([MochiTabBarScrollBehavior],下滚收成小胶囊、上滚展开)对应原 vendored FloatingTabBar
 * 的 rememberFloatingTabBarScrollConnection:由调用方 remember 该行为,并把它的
 * `nestedScrollConnection` 挂到滚动内容(NavHost)的 `Modifier.nestedScroll` 上。
 */
object AllBusDockDefaults {
    /** dock 胶囊高度(原型 `--dock-h:64px`,AceBus.html:44;与 MochiTabBarBehavior.height 默认值一致)。 */
    val Height: Dp = 64.dp

    /** dock 距屏幕左右边的留白(沿用原 AllBusNavHost 的横向 16dp)。 */
    val HorizontalMargin: Dp = 16.dp

    /** dock 距底部导航栏上沿的留白(原型 `bottom:18px`,AceBus.html:477)。 */
    val BottomMargin: Dp = 18.dp

    /**
     * 滚动内容的底部避让 = dock 全高([Height] + [BottomMargin])+ 最后一项与 dock 的组间距 16dp;
     * 导航栏 inset 由各屏按需另加。替换散落的魔法数(home 80dp / settings 88dp)统一取它(§5.1)。
     * 用 mochi 标题骨架(MochiLazyLargeTitleScaffold 族等)的页面无需手写:AllBusNavHost 已把 dock
     * 全高经 LocalMochiBottomBarInset 提供,骨架的 MochiTabScaffoldDefaults.contentBottomPadding()
     * 会自动取 max(导航栏 + 40dp, dock 全高 + 16dp)。
     */
    val ContentAvoidance: Dp = 98.dp
}

/**
 * AllBus 底部玻璃 dock,替换 vendored [io.allbus.core.component.floatingtabbar.FloatingTabBar]
 * (vendored 目录保留不删,detekt 豁免仅是存量,新代码不进该目录)。
 *
 * 布局:水平 [AllBusDockDefaults.HorizontalMargin]、底部 [AllBusDockDefaults.BottomMargin];
 * 底部导航栏 inset 由 MochiTabBar 的 windowInsets 默认值自行避开,调用方不要再叠 navigationBarsPadding。
 *
 * @param selected 当前选中项的键(与 [items] 的 [MochiTabItem.value] 同类型)
 * @param onValueChange 点击某项时回调其键;路由语义由调用方持有
 * @param items dock 项(全部普通 item,含搜索);图标按规范 §四 #7 用 MochiIonicon 描边/实心成对
 * @param scrollBehavior 滚动收起行为;其 nestedScrollConnection 由调用方挂到滚动内容上
 * @param modifier 应用于 dock 的修饰(定位/测量等);内部会再叠加 dock 边距
 * @param enabled 是否可交互
 */
@Composable
fun AllBusDockBar(
    selected: String,
    onValueChange: (String) -> Unit,
    items: ImmutableList<MochiTabItem<String>>,
    scrollBehavior: MochiTabBarScrollBehavior,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    MochiTabBar(
        selected = selected,
        onValueChange = onValueChange,
        items = items,
        scrollBehavior = scrollBehavior,
        enabled = enabled,
        onReselect = null,
        modifier = modifier.padding(
            start = AllBusDockDefaults.HorizontalMargin,
            end = AllBusDockDefaults.HorizontalMargin,
            bottom = AllBusDockDefaults.BottomMargin,
        ),
    )
}
