package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CapabilitySpec {

    @Test
    fun `wireName 与 op 名一一对应`() {
        assertEquals("route_catalog", Capability.ROUTE_CATALOG.wireName)
        assertEquals("stop_arrivals", Capability.STOP_ARRIVALS.wireName)
        assertEquals("stop_nearby", Capability.STOP_NEARBY.wireName)
        assertEquals("city_directory", Capability.CITY_DIRECTORY.wireName)
        assertEquals("arrival_details", Capability.ARRIVAL_DETAILS.wireName)
        assertEquals("notice_scopes", Capability.NOTICE_SCOPES.wireName)
        assertEquals("fare_info", Capability.FARE_INFO.wireName)
        assertEquals("fare_quote", Capability.FARE_QUOTE.wireName)
        assertEquals("station_detail", Capability.STATION_DETAIL.wireName)
        assertEquals("frequency_info", Capability.FREQUENCY_INFO.wireName)
        assertEquals("trip_modifications", Capability.TRIP_MODIFICATIONS.wireName)
        assertEquals(15, Capability.entries.size)
    }

    @Test
    fun `fromWire 双向一致`() {
        Capability.entries.forEach { assertEquals(it, Capability.fromWire(it.wireName)) }
        assertNull(Capability.fromWire("nope"))
    }
}
