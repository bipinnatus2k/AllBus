package io.allbus.core.data

import io.allbus.core.backend.BackendState
import io.allbus.core.model.Capability
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendRegistrySpec {

    @Test
    fun `插件只加载一次_失效时关闭并重新加载`() = runTest {
        var loads = 0
        var closes = 0
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val registry = BackendRegistry(
            nativeBackends = emptyList(),
            pluginProvider = {
                loads++
                listOf(RegisteredPlugin(backend) { closes++ })
            },
        )

        registry.states()
        registry.states()
        assertEquals(1, loads) // 两次 states 复用缓存,不重复创建 runtime

        registry.invalidate()
        assertEquals(1, closes)

        registry.states()
        assertEquals(2, loads)
    }

    @Test
    fun `原生占位后端_展示预协商的具体Disabled原因`() = runTest {
        val manifest = fakeManifest(capabilities = emptySet())
        val registry = BackendRegistry(
            nativeBackends = emptyList(),
            pluginProvider = { listOf(RegisteredPlugin(ManifestOnlyBackend(manifest, "gtfs 声明块缺失"))) },
        )
        val state = registry.states().single()
        assertTrue(state is BackendState.Disabled)
        assertEquals("gtfs 声明块缺失", (state as BackendState.Disabled).reason)
    }
}
