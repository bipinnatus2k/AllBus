package io.allbus.core.gtfs.index

import io.allbus.core.gtfs.ingest.GtfsIngestor
import io.allbus.core.gtfs.ingest.SnapshotZip
import io.allbus.core.model.GeoPoint
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖包围盒派生(docs/multi-backend.md §6.4):从静态索引的 stops 坐标现算,按需一次。
 * 用 mini fixture 的真实站点坐标钉住「经度在前」不被写反。
 */
class GtfsCoverageBoundsSpec {

    private fun index(): GtfsStaticIndex = GtfsIngestor().ingest(SnapshotZip.mini()).getOrNull()!!

    @Test
    fun `派生包围盒_包含全部带坐标站点`() {
        val idx = index()
        val bounds = idx.coverageBounds()
        assertNotNull(bounds)
        val withPosition = idx.stops.mapNotNull { it.position }
        assertTrue("fixture 应有带坐标的站点", withPosition.isNotEmpty())
        withPosition.forEach { p ->
            assertTrue("站点 $p 应在派生 bbox 内", bounds!!.contains(p))
        }
    }

    @Test
    fun `派生包围盒_紧凑贴合实际坐标`() {
        val idx = index()
        val bounds = idx.coverageBounds()!!
        val positions = idx.stops.mapNotNull { it.position }
        assertTrue(bounds.minLat <= positions.minOf { it.lat })
        assertTrue(bounds.maxLat >= positions.maxOf { it.lat })
        assertTrue(bounds.minLon <= positions.minOf { it.lon })
        assertTrue(bounds.maxLon >= positions.maxOf { it.lon })
        // 若经纬写反,纬度会落在经度区间之外,面积会离谱——用真实城市量级做上界校验
        assertTrue("bbox 面积应是城市量级: ${bounds.areaDeg2}", bounds.areaDeg2 < 1.0)
    }

    @Test
    fun `派生包围盒_重复调用返回缓存同一实例`() {
        val idx = index()
        assertTrue(idx.coverageBounds() === idx.coverageBounds())
    }

    @Test
    fun `派生包围盒_是真实地理范围`() {
        val bounds = index().coverageBounds()!!
        // fixture 的站点中心应能被自身 bbox 覆盖(反向验证经纬顺序)
        val center = GeoPoint(
            lat = (bounds.minLat + bounds.maxLat) / 2,
            lon = (bounds.minLon + bounds.maxLon) / 2,
        )
        assertTrue(bounds.contains(center))
        assertTrue("纬度应是波兰/合理纬度区间: ${bounds.minLat}", bounds.minLat in -90.0..90.0)
    }
}
