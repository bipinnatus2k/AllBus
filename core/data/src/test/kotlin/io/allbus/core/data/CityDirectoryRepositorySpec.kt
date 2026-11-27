package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CachedDirectory
import io.allbus.core.backend.CityDirectoryCache
import io.allbus.core.model.Capability
import io.allbus.core.model.CityInfo
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 城市目录仓库(docs/multi-backend.md §6.1):能力判定、TTL、失败保留快照、降级。 */
class CityDirectoryRepositorySpec {

    private val clock = FakeClock()
    private val shanghai = CityInfo("034", "上海", "上海市", GeoPoint(31.2304, 121.4737))
    private val beijing = CityInfo("010", "北京", "北京市", GeoPoint(39.9042, 116.4074))
    private val noCenter = CityInfo("999", "无名市")

    /** 内存快照端口(真实适配器是 DataStore)。 */
    private class MemoryCache : CityDirectoryCache {
        val entries = mutableMapOf<BackendId, CachedDirectory>()
        var stores = 0

        override suspend fun load(backendId: BackendId): CachedDirectory? = entries[backendId]

        override suspend fun store(backendId: BackendId, entry: CachedDirectory) {
            entries[backendId] = entry
            stores++
        }
    }

    private fun backend(
        id: String = "agg",
        declaresDirectory: Boolean = true,
    ): FakeBackend {
        val caps = if (declaresDirectory) {
            setOf(Capability.ROUTE_CATALOG, Capability.CITY_DIRECTORY)
        } else {
            setOf(Capability.ROUTE_CATALOG)
        }
        return FakeBackend(fakeManifest(id = id, capabilities = caps))
    }

    private fun repo(vararg backends: FakeBackend, cache: CityDirectoryCache = MemoryCache()) =
        CityDirectoryRepository(BackendRegistry(backends.toList()), cache, clock)

    private suspend fun readyOf(repo: CityDirectoryRepository, id: String = "agg"): CityDirectory.Ready =
        repo.directory(BackendId(id)) as CityDirectory.Ready

    @Test
    fun `未声明能力_NotApplicable_且不打上游`() = runTest {
        val b = backend(declaresDirectory = false)
        assertEquals(CityDirectory.NotApplicable, repo(b).directory(BackendId("agg")))
        assertEquals(0, b.cityDirectoryCalls)
    }

    @Test
    fun `后台不存在_NotApplicable`() = runTest {
        assertEquals(CityDirectory.NotApplicable, repo().directory(BackendId("missing")))
    }

    @Test
    fun `首次拉取_返回目录并落缓存`() = runTest {
        val cache = MemoryCache()
        val b = backend().also { it.cityDirectoryHandler = { TransitOutcome.Ok(listOf(shanghai, beijing)) } }
        val r = repo(b, cache = cache)
        val got = readyOf(r)
        assertEquals(listOf(shanghai, beijing), got.cities)
        assertTrue(!got.stale)
        assertEquals(1, b.cityDirectoryCalls)
        assertEquals(1, cache.stores)
    }

    @Test
    fun `TTL内复用快照_不重复拉取`() = runTest {
        val b = backend().also { it.cityDirectoryHandler = { TransitOutcome.Ok(listOf(shanghai)) } }
        val r = repo(b)
        readyOf(r)
        clock.advance(23 * 60 * 60 * 1000L)
        readyOf(r)
        assertEquals(1, b.cityDirectoryCalls)
    }

    @Test
    fun `超过TTL_重新拉取`() = runTest {
        val b = backend().also { it.cityDirectoryHandler = { TransitOutcome.Ok(listOf(shanghai)) } }
        val r = repo(b)
        readyOf(r)
        clock.advance(25 * 60 * 60 * 1000L)
        readyOf(r)
        assertEquals(2, b.cityDirectoryCalls)
    }

    @Test
    fun `拉取失败_保留上次快照并标记stale`() = runTest {
        var fail = false
        val b = backend().also {
            it.cityDirectoryHandler = {
                if (fail) TransitOutcome.Err(TransitError.Network()) else TransitOutcome.Ok(listOf(shanghai))
            }
        }
        val r = repo(b)
        readyOf(r)
        fail = true
        clock.advance(25 * 60 * 60 * 1000L)
        val stale = readyOf(r)
        assertEquals(listOf(shanghai), stale.cities)
        assertTrue("失败后应标记 stale", stale.stale)
    }

    @Test
    fun `从未成功且失败_Unavailable`() = runTest {
        val b = backend().also { it.cityDirectoryHandler = { TransitOutcome.Err(TransitError.Network()) } }
        assertEquals(CityDirectory.Unavailable, repo(b).directory(BackendId("agg")))
    }

    @Test
    fun `失败结果不写缓存`() = runTest {
        val cache = MemoryCache()
        val b = backend().also { it.cityDirectoryHandler = { TransitOutcome.Err(TransitError.Network()) } }
        repo(b, cache = cache).directory(BackendId("agg"))
        assertTrue(cache.entries.isEmpty())
        assertEquals(0, cache.stores)
    }

    @Test
    fun `持久层快照在TTL内_跨实例复用不打上游`() = runTest {
        val cache = MemoryCache().apply {
            entries[BackendId("agg")] = CachedDirectory(listOf(beijing), clock.millis())
        }
        val b = backend().also { it.cityDirectoryHandler = { TransitOutcome.Ok(listOf(shanghai)) } }
        val got = readyOf(repo(b, cache = cache))
        assertEquals(listOf(beijing), got.cities)
        assertEquals(0, b.cityDirectoryCalls)
    }

    @Test
    fun `无坐标城市_center为null_仍出现在目录`() = runTest {
        val b = backend().also { it.cityDirectoryHandler = { TransitOutcome.Ok(listOf(noCenter)) } }
        val city = readyOf(repo(b)).cities.single()
        assertEquals("无名市", city.name)
        assertEquals(null, city.center)
    }

    @Test
    fun `并发调用_单飞只拉一次`() = runTest {
        val b = backend().also { it.cityDirectoryHandler = { TransitOutcome.Ok(listOf(shanghai)) } }
        val r = repo(b)
        listOf(1, 2, 3).forEach { readyOf(r) }
        assertEquals(1, b.cityDirectoryCalls)
    }

    @Test
    fun `未声明能力的后端不因实现接口而暴露目录`() = runTest {
        // PluginBackend/FakeBackend 恒实现 provider:能力声明才是权威
        val b = backend(declaresDirectory = false).also {
            it.cityDirectoryHandler = { TransitOutcome.Ok(listOf(shanghai)) }
        }
        assertEquals(CityDirectory.NotApplicable, repo(b).directory(BackendId("agg")))
        assertEquals(0, b.cityDirectoryCalls)
    }
}
