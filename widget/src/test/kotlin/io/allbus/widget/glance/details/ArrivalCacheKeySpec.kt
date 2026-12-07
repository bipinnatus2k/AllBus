package io.allbus.widget.glance.details

import io.allbus.core.backend.BackendId
import io.allbus.core.data.SiteId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 到站缓存键:写(ArrivalCacheWorker)与读(RouteDetailsGlanceWidget)必须由同一个函数产出。
 *
 * 回归守护:提交 4e1e356 只给写方加了站点段,读方仍手拼 `<stopId>:<routeId?>`,两键永不相等,
 * 小组件刷新后恒显示「暂无到站」;而 GlanceRenderTest 用读方格式手造数据,测试是绿的。
 */
class ArrivalCacheKeySpec {

    @Test
    fun `same pin yields the same key on both sides`() {
        val pin = WidgetPin(stopId = "s1", routeId = "71")

        val written = arrivalCacheKey(pin.site, pin.stopId, pin.routeId)
        val read = arrivalCacheKey(SiteId.of(pin.backendId, pin.cityId), pin.stopId, pin.routeId)

        assertEquals("写方读方必须算出同一个键", written, read)
    }

    @Test
    fun `legacy pin without site keeps the site-less format`() {
        assertEquals(":s1:", arrivalCacheKey(null, "s1", null))
        assertEquals(":s1:71", arrivalCacheKey(null, "s1", "71"))
    }

    @Test
    fun `key carries backend and city so same id on different sites never collides`() {
        val demo = SiteId(BackendId("io.allbus.demo"))
        val shanghai = SiteId(BackendId("io.allbus.chelaile"), "034")
        val beijing = SiteId(BackendId("io.allbus.chelaile"), "010")

        assertEquals("io.allbus.demo/:s1:", arrivalCacheKey(demo, "s1", null))
        assertEquals("io.allbus.chelaile/034:s1:", arrivalCacheKey(shanghai, "s1", null))
        assertEquals("io.allbus.chelaile/010:s1:", arrivalCacheKey(beijing, "s1", null))
        assertNotEquals(arrivalCacheKey(shanghai, "s1", null), arrivalCacheKey(beijing, "s1", null))
    }

    /** 钉选行里落库的两列。 */
    private data class WidgetPin(val stopId: String, val routeId: String?, val backendId: String? = null, val cityId: String? = null) {
        val site: SiteId? get() = SiteId.of(backendId, cityId)
    }
}
