package io.allbus.feature.routedetail

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.FrequencyInfo
import java.time.LocalTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 方向级频率摘要(JVM Robolectric + Compose):有 headway 才有胶囊,缺省零布局。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN")
class RouteMetaBarFrequencySpec {

    @get:Rule
    val compose = createComposeRule()

    private fun setMetaBar(frequency: FrequencyInfo?) {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                RouteMetaBar(
                    startName = "火车站",
                    endName = "科技园区",
                    firstBus = LocalTime.of(6, 0),
                    lastBus = LocalTime.of(22, 30),
                    fare = "2 元",
                    frequency = frequency,
                    onToggleDirection = {},
                    onOpenSchedule = {},
                )
            }
        }
    }

    @Test
    fun `单一headway_展示每N分钟一班`() {
        setMetaBar(FrequencyInfo(headwaySeconds = 600))
        compose.onNodeWithText("每 10 分钟一班").assertExists()
    }

    @Test
    fun `区间headway_展示区间文案`() {
        setMetaBar(FrequencyInfo(headwayMinSeconds = 300, headwayMaxSeconds = 1200))
        compose.onNodeWithText("5–20 分钟一班").assertExists()
    }

    @Test
    fun `无频率数据_不渲染胶囊`() {
        setMetaBar(null)
        compose.onAllNodesWithText("分钟一班", substring = true).assertCountEquals(0)
    }
}
