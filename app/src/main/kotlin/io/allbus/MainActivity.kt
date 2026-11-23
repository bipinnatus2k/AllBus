package io.allbus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import io.allbus.core.designsystem.theme.AllBusGlassBackdrop
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.navigation.AllBusNavHost
import ui.feice.mochi.utils.mochiEnableEdgeToEdge

/** 新架构组合根(docs/architecture.md §2)。旧 io.allbus.ui.MainActivity 于 P9 删除。 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // mochi 版 edge-to-edge(docs/liquid-glass-migration.md §2.1):状态/导航栏全透明并
        // 关闭系统对比遮罩;系统栏图标对比交给 MochiTheme(systemBarAppearance = true)。
        mochiEnableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AllBusTheme {
                AllBusGlassBackdrop {
                    AllBusNavHost()
                }
            }
        }
    }
}
