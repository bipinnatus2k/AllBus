package io.allbus.core.gtfs.ingest

import io.allbus.core.gtfs.index.GtfsStaticIndex
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 快照编解码(docs/gtfs-native.md §17 L4 内存映像):roundtrip 等价、版本拒收、损坏拒收。 */
class SnapshotRoundTripSpec {

    private fun ingest(): GtfsStaticIndex {
        val zip = SnapshotZip.mini()
        return GtfsIngestor().ingest(zip).getOrNull()!!
    }

    private fun roundtrip(index: GtfsStaticIndex): GtfsStaticIndex {
        val bytes = ByteArrayOutputStream().let { out ->
            index.writeTo(DataOutputStream(out))
            out.toByteArray()
        }
        return GtfsStaticIndex.readFrom(DataInputStream(ByteArrayInputStream(bytes)))
    }

    @Test
    fun `roundtrip_查询面等价`() {
        val a = ingest()
        val b = roundtrip(a)

        assertEquals(a.feedInfo, b.feedInfo)
        assertEquals(a.routes(null), b.routes(null))
        assertEquals(a.routes("示例"), b.routes("示例"))
        assertEquals(a.routeDetail(RouteId("R1")), b.routeDetail(RouteId("R1")))
        assertEquals(a.stops("广场"), b.stops("广场"))
        assertEquals(
            a.routesServing(StopId("S2")),
            b.routesServing(StopId("S2")),
        )
        val now = Instant.parse("2026-07-01T00:00:00Z")
        assertEquals(
            a.scheduledDepartures(StopId("S2"), now, Duration.ofHours(3), 10),
            b.scheduledDepartures(StopId("S2"), now, Duration.ofHours(3), 10),
        )
        // 例外日语义随日历 bitset 保真
        val nowFri = Instant.parse("2026-07-02T23:50:00Z")
        assertEquals(
            a.scheduledDepartures(StopId("S2"), nowFri, Duration.ofMinutes(90), 10).size,
            b.scheduledDepartures(StopId("S2"), nowFri, Duration.ofMinutes(90), 10).size,
        )
    }

    @Test
    fun `roundtrip_站点层级与路径楼层保真`() {
        val a = StationHierarchyFixtures.index()
        val b = roundtrip(a)

        assertEquals(a.feedInfo, b.feedInfo)
        assertEquals(a.stops(""), b.stops(""))
        for (id in listOf("S0", "S1", "S2", "E1", "N1", "S5", "P9")) {
            assertEquals(a.stopByRawId(StopId(id)), b.stopByRawId(StopId(id)))
            assertEquals(a.stationDetail(StopId(id)), b.stationDetail(StopId(id)))
        }
        assertEquals(
            a.routeDetail(RouteId("R1"))!!.directions.flatMap { it.stops },
            b.routeDetail(RouteId("R1"))!!.directions.flatMap { it.stops },
        )
        assertEquals(
            a.nearby(io.allbus.core.model.GeoPoint(31.21, 121.41), null),
            b.nearby(io.allbus.core.model.GeoPoint(31.21, 121.41), null),
        )
        // 路径与楼层逐字段(含枚举/可空数值)往返
        assertEquals(a.stationDetail(StopId("S0"))!!.pathways, b.stationDetail(StopId("S0"))!!.pathways)
        assertEquals(a.stationDetail(StopId("S0"))!!.levels, b.stationDetail(StopId("S0"))!!.levels)
    }

    @Test
    fun `schema版本不符_拒收`() {
        val index = ingest()
        val bytes = ByteArrayOutputStream().let { out ->
            index.writeTo(DataOutputStream(out))
            out.toByteArray()
        }
        // 破坏 schemaVersion(偏移 4:magic 4 字节后)
        bytes[4] = 0x7F
        try {
            GtfsStaticIndex.readFrom(DataInputStream(ByteArrayInputStream(bytes)))
            error("应拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("版本"))
        }
    }

    @Test
    fun `magic不符_拒收`() {
        val bytes = "NOPE".toByteArray() + ByteArray(64)
        try {
            GtfsStaticIndex.readFrom(DataInputStream(ByteArrayInputStream(bytes)))
            error("应拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("快照"))
        }
    }
}
