package io.allbus.feature.routedetail

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.DirectionId
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FarePaymentMethod
import io.allbus.core.model.FareProduct
import io.allbus.core.model.FareQuote
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 发车时刻表弹层的票价详情区(JVM Robolectric + Compose):
 * 结构化摘要与起终点试算只在数据存在时出现;无数据时整区零节点。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN")
class ScheduleFareSectionSpec {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `摘要与试算_展示产品与换乘说明`() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                FareDetailSection(
                    fareInfo = FareInfo(
                        amount = 2.0,
                        amountText = "2.00",
                        currency = "CNY",
                        paymentMethod = FarePaymentMethod.BEFORE_BOARDING,
                        transfers = 1,
                        transferDurationMinutes = 60,
                        riderCategory = "成人",
                        media = "交通卡",
                        description = "可免费换乘 1 次 · 60 分钟内有效",
                    ),
                    quote = FareQuote(
                        amount = 2.0,
                        amountText = "2.00",
                        currency = "CNY",
                        products = listOf(
                            FareProduct(
                                id = "adult-single",
                                name = "成人单程票",
                                amount = 2.0,
                                amountText = "2.00",
                                currency = "CNY",
                            ),
                        ),
                        transferCount = 1,
                        description = "换乘 1 次 · 免费",
                    ),
                )
            }
        }
        compose.onNodeWithText("票价明细").assertExists()
        compose.onNodeWithText("上车前购票").assertExists()
        compose.onNodeWithText("可免费换乘 1 次").assertExists()
        compose.onNodeWithText("60 分钟内换乘有效").assertExists()
        compose.onNodeWithText("成人单程票").assertExists()
        compose.onNodeWithText("换乘 1 次 · 免费").assertExists()
        compose.onNodeWithText("起终点票价").assertExists()
    }

    @Test
    fun `仅旧fare字符串_不渲染票价详情区`() {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                FareDetailSection(fareInfo = null, quote = null)
            }
        }
        compose.onAllNodesWithText("票价明细").assertCountEquals(0)
        compose.onAllNodesWithText("起终点票价").assertCountEquals(0)
    }

    @Test
    fun `发车时刻表方向区_无票价数据时保留旧fare胶囊且无明细区`() {
        val direction = RouteDirection(
            id = DirectionId("0"),
            name = "去程",
            fare = "2 元",
            stops = listOf(
                StopOnRoute(StopId("S1"), "火车站", 0),
                StopOnRoute(StopId("S2"), "科技园区", 1),
            ),
        )
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                // MochiSheet 在 Robolectric 下是独立 window;直接测弹层内容(方向区)
                DirectionSchedule(direction = direction, quote = null)
            }
        }
        compose.onNodeWithText("票价").assertExists()
        compose.onNodeWithText("2 元").assertExists()
        compose.onAllNodesWithText("票价明细").assertCountEquals(0)
    }
}
