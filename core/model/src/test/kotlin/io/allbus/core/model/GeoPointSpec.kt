package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class GeoPointSpec {

    @Test
    fun `同点距离为零`() {
        val p = GeoPoint(39.9042, 116.4074)
        assertEquals(0.0, p.distanceMetersTo(p), 0.0)
    }

    @Test
    fun `赤道一度经纬约 111 公里`() {
        val origin = GeoPoint(0.0, 0.0)
        assertEquals(111_195.0, origin.distanceMetersTo(GeoPoint(1.0, 0.0)), 1.0)
        assertEquals(111_195.0, origin.distanceMetersTo(GeoPoint(0.0, 1.0)), 1.0)
    }

    @Test
    fun `纬度 60 度一度经度减半`() {
        val origin = GeoPoint(60.0, 0.0)
        assertEquals(55_597.0, origin.distanceMetersTo(GeoPoint(60.0, 1.0)), 1.0)
    }

    @Test
    fun `距离对称`() {
        val a = GeoPoint(39.9042, 116.4074)
        val b = GeoPoint(31.2304, 121.4737)
        assertEquals(a.distanceMetersTo(b), b.distanceMetersTo(a), 0.001)
    }
}
