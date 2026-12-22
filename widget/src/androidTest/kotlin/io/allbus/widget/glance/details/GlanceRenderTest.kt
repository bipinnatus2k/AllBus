package io.allbus.widget.glance.details

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.allbus.core.alerting.ArrivalCacheKey
import io.allbus.core.database.AllBusDatabase
import io.allbus.core.database.ArrivalCacheEntity
import io.allbus.core.database.WidgetPinEntity
import io.allbus.widget.R
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Glance 渲染 androidTest(他机执行):用 GlanceAppWidget.compose 生成 RemoteViews,
 * 再 apply 成真实 View 树检查文案。
 *
 * 说明:Widget 内 widgetId(GlanceId) 对未绑定的假 id 映射为 -1,因此测试以 appWidgetId=-1
 * 写入 pin/cache,覆盖「有钉选数据」与「无钉选」两个分支。
 */
@RunWith(AndroidJUnit4::class)
class GlanceRenderTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        context.deleteDatabase("allbus.db")
    }

    @After
    fun tearDown() {
        context.deleteDatabase("allbus.db")
    }

    @Test
    fun rendersPinnedStopAndArrivalLines() = runBlocking {
        val db = AllBusDatabase.create(context)
        db.widgetPinDao().upsert(
            WidgetPinEntity(appWidgetId = -1, stopId = "s1", routeId = null, directionId = null),
        )
        val data = WidgetCacheData(
            stopId = "s1",
            routeId = null,
            stopName = "中心站",
            fetchedAt = System.currentTimeMillis(),
            lines = listOf(
                WidgetCacheData.Line(routeName = "1路", etaMinutes = 4),
                WidgetCacheData.Line(routeName = "2路", atStop = true),
            ),
        )
        // 经写方同一个键函数造数:此前手拼 "s1:" 恰为读方旧格式,掩盖了读写键永不相等的回归
        db.arrivalCacheDao().upsert(
            ArrivalCacheEntity(
                stopKey = ArrivalCacheKey(site = null, stopId = "s1", routeId = null).toString(),
                json = Json.encodeToString(WidgetCacheData.serializer(), data),
                fetchedAt = data.fetchedAt,
            ),
        )
        db.close()

        val remoteViews = RouteDetailsGlanceWidget().compose(context)
        val texts = textOf(remoteViews.apply(context, null))

        val minutes = context.getString(R.string.widget_minutes, 4)
        val refresh = context.getString(R.string.widget_refresh)
        assertTrue("应显示站点名,实际:$texts", texts.contains("中心站"))
        assertTrue("应显示线路到站文案,实际:$texts", texts.any { it.contains("1路") && it.contains(minutes) })
        assertTrue("应显示刷新按钮,实际:$texts", texts.contains(refresh))
    }

    @Test
    fun rendersEmptyHintWithoutPinnedStop() = runBlocking {
        val remoteViews = RouteDetailsGlanceWidget().compose(context)
        val texts = textOf(remoteViews.apply(context, null))
        assertTrue("应显示未钉选提示,实际:$texts", texts.contains(context.getString(R.string.widget_no_pin)))
    }

    /** Glance RemoteViews 根是 ViewFlipper;递归收集全部 TextView 文本。 */
    private fun textOf(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { textOf(view.getChildAt(it)) }
        else -> emptyList()
    }
}
