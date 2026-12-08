package io.allbus.feature.routedetail

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FarePaymentMethod
import java.time.LocalTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 线路信息条票价区(JVM Robolectric + Compose):结构化 fareInfo 优先、旧 fare 字符串回落、
 * 两者都空时完全不渲染票价文案。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN")
class RouteMetaBarFareSpec {

    @get:Rule
    val compose = createComposeRule()

    private fun setMetaBar(fare: String?, fareInfo: FareInfo?) {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                RouteMetaBar(
                    startName = "火车站",
                    endName = "科技园区",
                    firstBus = LocalTime.of(6, 0),
                    lastBus = LocalTime.of(22, 30),
                    fare = fare,
                    fareInfo = fareInfo,
                    onToggleDirection = {},
                    onOpenSchedule = {},
                )
            }
        }
    }

    @Test
    fun `结构化票价_展示金额支付方式换乘票种与介质`() {
        setMetaBar(
            fare = "2.00 CNY",
            fareInfo = FareInfo(
                amount = 2.0,
                amountText = "2.00",
                currency = "CNY",
                paymentMethod = FarePaymentMethod.ON_BOARD,
                transfers = 1,
                transferDurationMinutes = 90,
                riderCategory = "成人",
                media = "交通卡",
            ),
        )
        compose.onNodeWithText("票价 2.00 CNY").assertExists()
        compose.onNodeWithText("上车购票").assertExists()
        compose.onNodeWithText("可免费换乘 1 次").assertExists()
        compose.onNodeWithText("90 分钟内换乘有效").assertExists()
        compose.onNodeWithText("票种 成人").assertExists()
        compose.onNodeWithText("介质 交通卡").assertExists()
    }

    @Test
    fun `无结构化数据_保留旧fare字符串`() {
        setMetaBar(fare = "2 元", fareInfo = null)
        compose.onNodeWithText("票价 2 元").assertExists()
        compose.onAllNodesWithText("上车购票").assertCountEquals(0)
    }

    @Test
    fun `票价数据缺失_不渲染票价区`() {
        setMetaBar(fare = null, fareInfo = null)
        compose.onAllNodesWithText("票价", substring = true).assertCountEquals(0)
    }

    @Test
    fun `结构化金额优先于旧字符串`() {
        setMetaBar(
            fare = "旧文案",
            fareInfo = FareInfo(amount = 2.0, amountText = "2.00", currency = "CNY"),
        )
        compose.onNodeWithText("票价 2.00 CNY").assertExists()
        compose.onAllNodesWithText("票价 旧文案").assertCountEquals(0)
    }
}
