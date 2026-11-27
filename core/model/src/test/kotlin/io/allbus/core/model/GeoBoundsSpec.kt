package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoBoundsSpec {

    /** 埃乌克(MZK Ełk)大致范围,经纬度都与纬度同数量级,便于验证「经度在前」不被写反。 */
    private val elk = GeoBounds(minLon = 22.30, minLat = 53.78, maxLon = 22.42, maxLat = 53.86)

    @Test
    fun `包含盒内点_排除盒外点`() {
        assertTrue(elk.contains(GeoPoint(53.82, 22.36)))
        assertFalse(elk.contains(GeoPoint(53.82, 21.00))) // 经度出界
        assertFalse(elk.contains(GeoPoint(52.00, 22.36))) // 纬度出界
    }

    @Test
    fun `边界点算包含`() {
        assertTrue(elk.contains(GeoPoint(53.78, 22.30)))
        assertTrue(elk.contains(GeoPoint(53.86, 22.42)))
    }

    @Test
    fun `经纬颠倒_构造即失败`() {
        // 把 (lat, lon) 顺序写进 bounds:上海 121.47E / 31.23N → 纬度 121 越界
        val failure = runCatching { GeoBounds(minLon = 31.23, minLat = 121.47, maxLon = 31.24, maxLat = 121.48) }
        assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `min大于max_构造即失败`() {
        val failure = runCatching { GeoBounds(minLon = 22.50, minLat = 53.80, maxLon = 22.30, maxLat = 53.90) }
        assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `面积_更具体的盒更小`() {
        val cityLevel = GeoBounds(minLon = 22.30, minLat = 53.78, maxLon = 22.42, maxLat = 53.86)
        val national = GeoBounds(minLon = 14.10, minLat = 49.00, maxLon = 24.15, maxLat = 54.84)
        assertTrue(cityLevel.areaDeg2 < national.areaDeg2)
    }

    @Test
    fun `面积_点状盒为零`() {
        val p = GeoPoint(53.82, 22.36)
        assertEquals(0.0, GeoBounds(p.lon, p.lat, p.lon, p.lat).areaDeg2, 0.0)
    }
}
