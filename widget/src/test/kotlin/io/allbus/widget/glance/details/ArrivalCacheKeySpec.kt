package io.allbus.widget.glance.details

import io.allbus.core.alerting.ArrivalCacheKey
import io.allbus.core.backend.BackendId
import io.allbus.core.data.SiteId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 到站缓存键:写(ArrivalCacheWorker)与读(RouteDetailsGlanceWidget)必须由同一构造产出(工单 13 迁入 :core:alerting)。
 *
 * 回归守护:提交 4e1e356 只给写方加了站点段,读方仍手拼 `<stopId>:<routeId?>`,两键永不相等,
 * 小组件刷新后恒显示「暂无到站」;而 GlanceRenderTest 用读方格式手造数据,测试是绿的。
 */
class ArrivalCacheKeySpec {

    @Test
    fun `same pin yields the same key on both sides`() {
        val pin = WidgetPin(stopId = "s1", routeId = "71")

        val written = ArrivalCacheKey(pin.site, pin.stopId, pin.routeId).toString()
        val read = ArrivalCacheKey(SiteId.of(pin.backendId, pin.cityId), pin.stopId, pin.routeId).toString()

        assertEquals("写方读方必须算出同一个键", written, read)
    }

    @Test
    fun `legacy pin without site keeps the site-less format`() {
        assertEquals(":s1:", ArrivalCacheKey(null, "s1", null).toString())
        assertEquals(":s1:71", ArrivalCacheKey(null, "s1", "71").toString())
    }

    @Test
    fun `key carries backend and city so same id on different sites never collides`() {
        val demo = SiteId(BackendId("io.allbus.demo"))
        val shanghai = SiteId(BackendId("io.allbus.chelaile"), "034")
        val beijing = SiteId(BackendId("io.allbus.chelaile"), "010")

        assertEquals("io.allbus.demo/:s1:", ArrivalCacheKey(demo, "s1", null).toString())
        assertEquals("io.allbus.chelaile/034:s1:", ArrivalCacheKey(shanghai, "s1", null).toString())
        assertEquals("io.allbus.chelaile/010:s1:", ArrivalCacheKey(beijing, "s1", null).toString())
        assertNotEquals(ArrivalCacheKey(shanghai, "s1", null).toString(), ArrivalCacheKey(beijing, "s1", null).toString())
    }

    /** 钉选行里落库的两列。 */
    private data class WidgetPin(val stopId: String, val routeId: String?, val backendId: String? = null, val cityId: String? = null) {
        val site: SiteId? get() = SiteId.of(backendId, cityId)
    }
}
