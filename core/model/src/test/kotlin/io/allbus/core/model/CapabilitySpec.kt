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
        assertEquals(8, Capability.entries.size)
    }

    @Test
    fun `fromWire 双向一致`() {
        Capability.entries.forEach { assertEquals(it, Capability.fromWire(it.wireName)) }
        assertNull(Capability.fromWire("nope"))
    }
}
