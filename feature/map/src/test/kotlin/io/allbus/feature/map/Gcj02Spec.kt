package io.allbus.feature.map

import io.allbus.core.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Gcj02Spec {

    @Test
    fun `tiananmen transforms to known gcj02 coordinate`() {
        val source = GeoPoint(39.9087, 116.3975)
        val converted = wgs84ToGcj02(source)

        assertEquals(39.9101, converted.lat, 0.0005)
        assertEquals(116.4038, converted.lon, 0.0005)
        assertNotEquals(source.lat, converted.lat)
        assertNotEquals(source.lon, converted.lon)
    }

    @Test
    fun `coordinates outside china are returned unchanged`() {
        val newYork = GeoPoint(40.7128, -74.0060)
        assertEquals(newYork, wgs84ToGcj02(newYork))

        val london = GeoPoint(51.5074, -0.1278)
        assertEquals(london, wgs84ToGcj02(london))

        val sydney = GeoPoint(-33.8688, 151.2093)
        assertEquals(sydney, wgs84ToGcj02(sydney))

        val tokyo = GeoPoint(35.6762, 139.6503)
        assertEquals(tokyo, wgs84ToGcj02(tokyo))
    }

    @Test
    fun `out of range and non finite values are returned unchanged`() {
        val badLat = GeoPoint(95.0, 116.3975)
        assertEquals(badLat, wgs84ToGcj02(badLat))

        val badLon = GeoPoint(39.9, 200.0)
        assertEquals(badLon, wgs84ToGcj02(badLon))

        val nan = GeoPoint(Double.NaN, 116.3975)
        assertEquals(nan.lat, wgs84ToGcj02(nan).lat, 0.0)
        assertEquals(nan.lon, wgs84ToGcj02(nan).lon, 0.0)

        val infinite = GeoPoint(39.9, Double.POSITIVE_INFINITY)
        assertEquals(infinite.lon, wgs84ToGcj02(infinite).lon, 0.0)
        assertTrue(wgs84ToGcj02(infinite).lat == 39.9)
    }

    @Test
    fun `out of china rectangle predicate matches standard bounds`() {
        assertTrue(outOfChina(39.9, 116.4).not())
        assertTrue(outOfChina(40.7, -74.0))
        assertTrue(outOfChina(60.0, 100.0))
        assertTrue(outOfChina(30.0, 140.0))
    }
}
