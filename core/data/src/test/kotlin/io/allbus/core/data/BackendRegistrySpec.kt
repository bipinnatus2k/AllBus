package io.allbus.core.data

import io.allbus.core.model.Capability
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
}