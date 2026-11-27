package io.allbus

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.allbus.core.designsystem.theme.AllBusGlassBackdrop
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.navigation.AllBusNavHost
import ui.feice.mochi.utils.mochiEnableEdgeToEdge

/** 新架构组合根(docs/architecture.md §2)。旧 io.allbus.ui.MainActivity 于 P9 删除。 */
class MainActivity : ComponentActivity() {
    /** 深链 `allbus://station?stopId=…&routeId=…`;消费后由 AllBusNavHost 清空,避免重组重复压栈。 */
    private var deepLink by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // mochi 版 edge-to-edge(docs/liquid-glass-migration.md §2.1):状态/导航栏全透明并
        // 关闭系统对比遮罩;系统栏图标对比交给 MochiTheme(systemBarAppearance = true)。
        mochiEnableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 进程重建时 MochiNavigator 已从保存状态恢复返回栈,不再重放启动 intent。
        if (savedInstanceState == null) deepLink = intent?.data
        setContent {
            AllBusTheme {
                AllBusGlassBackdrop {
                    AllBusNavHost(
                        deepLink = deepLink,
                        onConsumeDeepLink = { deepLink = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLink = intent.data
    }
}
