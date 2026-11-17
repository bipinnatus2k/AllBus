package io.allbus.core.backend

import io.allbus.core.model.Capability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NegotiationSpec {

    @Test
    fun `manifest 全能力与宿主全能力交集为全量_Active`() {
        val m = manifestOf(capabilities = Capability.entries.toSet())
        val state = Negotiation.negotiate(m)
        val active = state as BackendState.Active
        assertEquals(Capability.entries.toSet(), active.granted)
        assertEquals(Capability.entries.toSet(), active.manifest.capabilities)
    }

    @Test
    fun `协议 major 不匹配_Disabled`() {
        val m = manifestOf(capabilities = setOf(Capability.NOTICES), protocol = "allbus.transit/2")
        val state = Negotiation.negotiate(m)
        assertTrue(state is BackendState.Disabled)
        assertTrue((state as BackendState.Disabled).reason.contains("allbus.transit/2"))
        assertTrue(state.reason.contains(Negotiation.HOST_PROTOCOL))
    }

    @Test
    fun `minHostApi 高于宿主_Disabled`() {
        val m = manifestOf(capabilities = setOf(Capability.NOTICES))
            .copy(minHostApi = Negotiation.HOST_API + 1)
        val state = Negotiation.negotiate(m)
        assertTrue(state is BackendState.Disabled)
        assertTrue((state as BackendState.Disabled).reason.contains("宿主 API"))
    }

    @Test
    fun `宿主能力子集_授予交集`() {
        val m = manifestOf(capabilities = Capability.entries.toSet())
        val hostCaps = setOf(Capability.ROUTE_CATALOG, Capability.STOP_ARRIVALS)
        val active = Negotiation.negotiate(m, hostCaps) as BackendState.Active
        assertEquals(hostCaps, active.granted)
    }

    @Test
    fun `交集为空_Disabled`() {
        val m = manifestOf(capabilities = setOf(Capability.NOTICES))
        val state = Negotiation.negotiate(m, hostCaps = setOf(Capability.STOP_SEARCH))
        assertTrue(state is BackendState.Disabled)
    }
}
