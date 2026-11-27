package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CITY_AUTO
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
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 自动选城(docs/multi-backend.md §7.2/§8):目录最近城市 + 阈值 + 缓存 + 优先级。
 * 两条最关键的:**手动永远优先于自动**;无法确定时返回 null(不猜作者默认城市)。
 */
class AutoCityResolverSpec {

    private val clock = FakeClock()
    private val agg = BackendId("agg")

    private val shanghai = CityInfo("034", "上海", "上海市", GeoPoint(31.2304, 121.4737))
    private val beijing = CityInfo("010", "北京", "北京市", GeoPoint(39.9042, 116.4074))
    private val noCenter = CityInfo("999", "无名市")

    private fun backend(cities: List<CityInfo>): FakeBackend =
        FakeBackend(
            fakeManifest(id = "agg", capabilities = setOf(Capability.CITY_DIRECTORY), cityParam = "cityId"),
        ).also { it.cityDirectoryHandler = { TransitOutcome.Ok(cities) } }

    private class MemoryCache : CityDirectoryCache {
        override suspend fun load(backendId: BackendId): CachedDirectory? = null
        override suspend fun store(backendId: BackendId, entry: CachedDirectory) = Unit
    }

    /** 固定定位(或 null)的假 provider,顺带计数。 */
    private class FakeLocation(private val point: GeoPoint?) : LocationProvider {
        var reads = 0
        override suspend fun lastKnownLocation(): GeoPoint? {
            reads++
            return point
        }
    }

    private fun resolver(
        vararg backends: FakeBackend,
        location: GeoPoint?,
    ): AutoCityResolver {
        val directories = CityDirectoryRepository(
            registry = BackendRegistry(backends.toList()),
            cache = MemoryCache(),
            clock = clock,
        )
        return AutoCityResolver(
            directories = directories,
            location = FakeLocation(location),
            clock = clock,
        )
    }

    @Test
    fun `定位在上海_选上海`() = runTest {
        val r = resolver(backend(listOf(shanghai, beijing)), location = GeoPoint(31.23, 121.47))
        assertEquals("034", r.cityFor(agg))
    }

    @Test
    fun `定位在北京_选北京`() = runTest {
        val r = resolver(backend(listOf(shanghai, beijing)), location = GeoPoint(39.90, 116.41))
        assertEquals("010", r.cityFor(agg))
    }

    @Test
    fun `无定位_返回null_不猜默认城市`() = runTest {
        val r = resolver(backend(listOf(shanghai, beijing)), location = null)
        assertNull("无定位时必须诚实返回 null", r.cityFor(agg))
    }

    @Test
    fun `所有城市都太远_返回null`() = runTest {
        // 定位在纽约,目录只有中国城市 → 超出 120km 阈值
        val r = resolver(backend(listOf(shanghai, beijing)), location = GeoPoint(40.71, -74.00))
        assertNull(r.cityFor(agg))
    }

    @Test
    fun `无坐标城市不参与自动选择`() = runTest {
        val r = resolver(backend(listOf(noCenter, shanghai)), location = GeoPoint(31.23, 121.47))
        assertEquals("没有坐标的城市只能手选", "034", r.cityFor(agg))
    }

    @Test
    fun `目录里全无坐标_返回null`() = runTest {
        val r = resolver(backend(listOf(noCenter)), location = GeoPoint(31.23, 121.47))
        assertNull(r.cityFor(agg))
    }

    @Test
    fun `未声明城市目录能力_返回null`() = runTest {
        val plain = FakeBackend(fakeManifest(id = "agg", capabilities = setOf(Capability.ROUTE_CATALOG)))
        val r = resolver(plain, location = GeoPoint(31.23, 121.47))
        assertNull(r.cityFor(agg))
    }

    @Test
    fun `目录拉取失败_返回null`() = runTest {
        val failing = backend(emptyList()).also {
            it.cityDirectoryHandler = { TransitOutcome.Err(TransitError.Network()) }
        }
        val r = resolver(failing, location = GeoPoint(31.23, 121.47))
        assertNull(r.cityFor(agg))
    }

    @Test
    fun `结果按TTL缓存_不重复读定位`() = runTest {
        val directories = CityDirectoryRepository(
            registry = BackendRegistry(listOf(backend(listOf(shanghai)))),
            cache = MemoryCache(),
            clock = clock,
        )
        val location = FakeLocation(GeoPoint(31.23, 121.47))
        val r = AutoCityResolver(directories = directories, location = location, clock = clock)
        r.cityFor(agg)
        r.cityFor(agg)
        assertEquals("TTL 内只用读一次定位", 1, location.reads)

        clock.advance(61_000)
        r.cityFor(agg)
        assertEquals(2, location.reads)
    }

    @Test
    fun `invalidate后重新解析`() = runTest {
        val directories = CityDirectoryRepository(
            registry = BackendRegistry(listOf(backend(listOf(shanghai)))),
            cache = MemoryCache(),
            clock = clock,
        )
        val location = FakeLocation(GeoPoint(31.23, 121.47))
        val r = AutoCityResolver(directories = directories, location = location, clock = clock)
        r.cityFor(agg)
        r.invalidate()
        r.cityFor(agg)
        assertEquals(2, location.reads)
    }

    // ── 优先级(唯一规则) ────────────────────────────────────────────────────

    @Test
    fun `手动指定优先于自动`() {
        assertEquals("034", AutoCityResolver.selectCity("034", "010"))
    }

    @Test
    fun `自动哨兵_用自动结果`() {
        assertEquals("010", AutoCityResolver.selectCity(CITY_AUTO, "010"))
        assertEquals("010", AutoCityResolver.selectCity(null, "010"))
        assertEquals("010", AutoCityResolver.selectCity("", "010"))
        assertEquals("010", AutoCityResolver.selectCity("   ", "010"))
    }

    @Test
    fun `自动结果为空_返回null`() {
        assertNull(AutoCityResolver.selectCity(CITY_AUTO, null))
        assertNull(AutoCityResolver.selectCity(null, null))
    }
}
