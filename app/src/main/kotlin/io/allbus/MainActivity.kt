package io.allbus

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.designsystem.theme.AllBusGlassBackdrop
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.ThemeColor
import io.allbus.navigation.AllBusNavHost
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.koin.mp.KoinPlatform
import ui.feice.mochi.utils.mochiEnableEdgeToEdge

/** 新架构组合根(docs/architecture.md §2)。旧 io.allbus.ui.MainActivity 于 P9 删除。 */
class MainActivity : ComponentActivity() {
    /** 深链 `allbus://station?stopId=…&routeId=…` / `allbus://commute?taskId=…`;消费后由 AllBusNavHost 清空,避免重组重复压栈。 */
    private var deepLink by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // mochi 版 edge-to-edge(docs/liquid-glass-migration.md §2.1):状态/导航栏全透明并
        // 关闭系统对比遮罩;系统栏图标对比交给 MochiTheme(systemBarAppearance = true)。
        mochiEnableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 进程重建时 MochiNavigator 已从保存状态恢复返回栈,不再重放启动 intent。
        if (savedInstanceState == null) deepLink = intent?.data
        val settings = KoinPlatform.getKoin().get<SettingsStore>()
        // 外观设置(v3 工单 03):DataStore 首读是本地小文件,在 setContent 前同步读一次初值,
        // 保证首帧就是已保存的外观、不先闪默认主题再跳变;之后的变化由 collectAsStateWithLifecycle 接管。
        val initialAppearance = runBlocking {
            AppearanceSettings(
                backgroundMode = settings.backgroundModeFlow().first(),
                themeColor = settings.themeColorFlow().first(),
                ambienceStrength = settings.ambienceStrengthFlow().first(),
                followDayNightEnabled = settings.followDayNightEnabledFlow().first(),
            )
        }
        setContent {
            val backgroundMode by settings.backgroundModeFlow()
                .collectAsStateWithLifecycle(initialValue = initialAppearance.backgroundMode)
            val themeColor by settings.themeColorFlow()
                .collectAsStateWithLifecycle(initialValue = initialAppearance.themeColor)
            val ambienceStrength by settings.ambienceStrengthFlow()
                .collectAsStateWithLifecycle(initialValue = initialAppearance.ambienceStrength)
            val followDayNightEnabled by settings.followDayNightEnabledFlow()
                .collectAsStateWithLifecycle(initialValue = initialAppearance.followDayNightEnabled)
            val isDarkTheme = resolveDarkTheme(
                followDayNightEnabled = followDayNightEnabled,
                systemInDarkTheme = isSystemInDarkTheme(),
            )
            AllBusTheme(
                isDarkTheme = isDarkTheme,
                backgroundMode = backgroundMode,
                themeColor = themeColor,
                ambienceStrength = ambienceStrength,
            ) {
                AllBusGlassBackdrop {
                    AllBusNavHost(
                        deepLink = deepLink,
                        onConsumeDeepLink = { deepLink = null },
                        backgroundMode = backgroundMode,
                        ambienceStrength = ambienceStrength,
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

/** MainActivity 首帧需要的外观设置快照(与 SettingsStore 默认值一致)。 */
private data class AppearanceSettings(
    val backgroundMode: BackgroundMode,
    val themeColor: ThemeColor,
    val ambienceStrength: Int,
    val followDayNightEnabled: Boolean,
)

/**
 * 「跟随昼夜变化」开关解析:开启时跟随系统深浅;关闭时不随系统深色主题切换——
 * 本轮没有手动深色开关,取「不跟随 = 浅色」(docs/v3-design-alignment-plan.md §3.3 S4)。
 */
private fun resolveDarkTheme(followDayNightEnabled: Boolean, systemInDarkTheme: Boolean): Boolean =
    followDayNightEnabled && systemInDarkTheme
