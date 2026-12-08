package io.allbus.feature.routedetail

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.ReplacementStop
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TripModification
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 临时改道横幅(JVM Robolectric + Compose):有数据才出现,替换站文案随数据变化。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN")
class DetourBannerUiSpec {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `无改道_横幅不渲染`() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                DetourBanner(modifications = emptyList())
            }
        }
        compose.onAllNodesWithTag("route/detour-banner").assertCountEquals(0)
    }

    @Test
    fun `有改道_展示标题说明与替换站`() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                DetourBanner(
                    modifications = listOf(
                        TripModification(
                            id = "m1",
                            title = "1路临时改道",
                            description = "因道路施工,双向绕行",
                            replacedStopIds = listOf(StopId("S1")),
                            replacementStops = listOf(
                                ReplacementStop(StopOnRoute(StopId("S4"), "南门", 0)),
                                ReplacementStop(StopOnRoute(StopId("S5"), "东广场", 1)),
                            ),
                        ),
                    ),
                )
            }
        }
        compose.onNodeWithTag("route/detour-banner").assertExists()
        compose.onNodeWithText("1路临时改道").assertExists()
        compose.onNodeWithText("因道路施工,双向绕行").assertExists()
        compose.onNodeWithText("调整停靠 南门、东广场").assertExists()
    }
}
