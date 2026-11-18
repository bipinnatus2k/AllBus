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

    // ── 协议族 + major 双匹配(gtfs-native.md §6.2,钉死「只比 major」洞) ──

    @Test
    fun `gtfs 协议族_有可用能力_Active`() {
        val m = manifestOf(capabilities = setOf(Capability.ROUTE_CATALOG), protocol = "allbus.gtfs/1")
        val active = Negotiation.negotiate(m) as BackendState.Active
        assertEquals(setOf(Capability.ROUTE_CATALOG), active.granted)
    }

    @Test
    fun `未知协议族_Disabled_永不执行`() {
        val m = manifestOf(capabilities = setOf(Capability.NOTICES), protocol = "allbus.wasm/1")
        val state = Negotiation.negotiate(m)
        assertTrue(state is BackendState.Disabled)
        assertTrue((state as BackendState.Disabled).reason.contains("allbus.wasm"))
    }

    @Test
    fun `gtfs 协议 major 不匹配_Disabled`() {
        val m = manifestOf(capabilities = setOf(Capability.NOTICES), protocol = "allbus.gtfs/2")
        val state = Negotiation.negotiate(m)
        assertTrue(state is BackendState.Disabled)
        assertTrue((state as BackendState.Disabled).reason.contains("allbus.gtfs/2"))
    }

    @Test
    fun `原生族空能力_不判Disabled_能力由工厂派生`() {
        // allbus.gtfs 作者的 manifest 不写 capabilities(宿主从 feeds 派生)
        val m = manifestOf(capabilities = emptySet(), protocol = "allbus.gtfs/1", engine = EngineKind.NATIVE)
        val active = Negotiation.negotiate(m) as BackendState.Active
        assertTrue(active.granted.isEmpty())
    }

    @Test
    fun `QuickJS空能力_仍Disabled`() {
        val m = manifestOf(capabilities = emptySet(), protocol = "allbus.transit/1", engine = EngineKind.QUICKJS)
        assertTrue(Negotiation.negotiate(m) is BackendState.Disabled)
    }

    // ── 准备态透传(设置页进度卡片) ──

    @Test
    fun `准备态透传_Active携带`() {
        val m = manifestOf(capabilities = setOf(Capability.NOTICES))
        val prep: BackendPreparation = BackendPreparation.Downloading(bytesSoFar = 1, bytesTotal = 2)
        val active = Negotiation.negotiate(m, preparation = prep) as BackendState.Active
        assertEquals(prep, active.preparation)
    }

    @Test
    fun `无准备态_Active携带null`() {
        val active = Negotiation.negotiate(manifestOf(capabilities = setOf(Capability.NOTICES))) as BackendState.Active
        assertEquals(null, active.preparation)
    }
}
