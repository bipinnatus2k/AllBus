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

    /** v1 摘要 + v2 全表:票价数据必须原样穿过快照(版本 3)。 */
    private fun ingestWithFares(): GtfsStaticIndex {
        val zip = SnapshotZip.mini(
            mapOf(
                "fare_attributes.txt" to """
                    fare_id,price,currency_type,payment_method,transfers,transfer_duration
                    F1,2.00,CNY,0,1,5400
                """.trimIndent() + "\n",
                "fare_rules.txt" to """
                    fare_id,route_id
                    F1,R1
                """.trimIndent() + "\n",
                "fare_media.txt" to """
                    fare_media_id,fare_media_name,fare_media_type
                    M1,交通卡,2
                """.trimIndent() + "\n",
                "fare_products.txt" to """
                    fare_product_id,fare_product_name,rider_category_id,fare_media_id,amount,currency
                    P1,单程票,ADULT,M1,2.00,CNY
                """.trimIndent() + "\n",
                "fare_leg_rules.txt" to """
                    leg_group_id,network_id,from_area_id,to_area_id,from_timeframe_group_id,to_timeframe_group_id,fare_product_id,rule_priority
                    G1,N1,A1,A2,TG1,,P1,3
                """.trimIndent() + "\n",
                "fare_transfer_rules.txt" to """
                    from_leg_group_id,to_leg_group_id,transfer_count,duration_limit,duration_limit_type,fare_transfer_type,fare_product_id
                    G1,G1,1,3600,1,0,
                """.trimIndent() + "\n",
                "fare_leg_join_rules.txt" to """
                    from_network_id,to_network_id,from_stop_id,to_stop_id
                    N1,N1,S2,S2
                """.trimIndent() + "\n",
                "areas.txt" to "area_id,area_name\nA1,一区\n",
                "stop_areas.txt" to "area_id,stop_id\nA1,S1\n",
                "networks.txt" to "network_id,network_name\nN1,城区\n",
                "route_networks.txt" to "network_id,route_id\nN1,R1\n",
                "rider_categories.txt" to "rider_category_id,rider_category_name,is_default_fare_category,eligibility_url\nADULT,成人,1,\n",
                "timeframes.txt" to "timeframe_group_id,start_time,end_time,service_id\nTG1,06:00:00,10:00:00,WKDY\n",
            ),
        )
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
    fun `roundtrip_票价表与线路方向fareInfo保真`() {
        val a = ingestWithFares()
        val b = roundtrip(a)
        assertEquals(a.fareTables, b.fareTables)
        assertEquals(a.routeDetail(RouteId("R1")), b.routeDetail(RouteId("R1")))
        assertEquals(a.routeDetail(RouteId("R2")), b.routeDetail(RouteId("R2")))
        val dir = b.routeDetail(RouteId("R1"))!!.directions.first()
        assertEquals("2.00 CNY", dir.fare)
        assertEquals(2.0, dir.fareInfo!!.amount!!, 0.0001)
        assertEquals("CNY", dir.fareInfo!!.currency)
        assertEquals("P1", b.fareTables!!.products.single().id)
        assertEquals(3, b.fareTables!!.legRules.single().rulePriority)
        assertEquals(1, b.fareTables!!.transferRules.single().transferCount)
    }

    @Test
    fun `roundtrip_频率制班次与方向headway保真`() {
        val a = GtfsIngestor().ingest(
            SnapshotZip.mini(
                mapOf(
                    "frequencies.txt" to """
                        trip_id,start_time,end_time,headway_secs,exact_times
                        T1,06:00:00,07:00:00,300,1
                        T5,10:00:00,12:00:00,600,0
                        T6,25:00:00,26:00:00,1800,0
                    """.trimIndent() + "\n",
                ),
            ),
        ).getOrNull()!!
        val b = roundtrip(a)

        assertTrue(a.hasFrequencies)
        assertEquals(a.hasFrequencies, b.hasFrequencies)
        assertEquals(a.routeDetail(RouteId("R1")), b.routeDetail(RouteId("R1")))
        assertEquals(a.routeDetail(RouteId("R2")), b.routeDetail(RouteId("R2")))
        val now = Instant.parse("2026-07-01T01:55:00Z")
        assertEquals(
            a.scheduledDepartures(StopId("S1"), now, Duration.ofMinutes(40), 10),
            b.scheduledDepartures(StopId("S1"), now, Duration.ofMinutes(40), 10),
        )
        assertEquals(
            a.scheduledDepartures(StopId("S3"), now, Duration.ofMinutes(40), 10),
            b.scheduledDepartures(StopId("S3"), now, Duration.ofMinutes(40), 10),
        )
        assertEquals(
            a.hasDeparture(StopId("S1"), now, Duration.ofMinutes(10)),
            b.hasDeparture(StopId("S1"), now, Duration.ofMinutes(10)),
        )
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

    /** v5:RouteRec 的 route_type/agency 字段随快照保真(公告 route_type/agency 作用域命中依赖它)。 */
    @Test
    fun `roundtrip_线路routeType与agency保真`() {
        val a = ingest()
        val b = roundtrip(a)
        assertEquals(a.routes(null), b.routes(null))
        val r1 = b.routes(null).single { it.id.raw == "R1" }
        assertEquals(3, r1.routeTypeCode)
        assertEquals("DAX", r1.agencyId)
        assertEquals("示例公交", r1.agencyName)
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
