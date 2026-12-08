package io.allbus.core.gtfs.ingest

import io.allbus.core.gtfs.index.GtfsStaticIndex
import io.allbus.core.model.FarePaymentMethod
import io.allbus.core.model.RouteId
import io.allbus.core.model.TransitOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GTFS Fares v1/v2 摄入:表挂载、v1 线路摘要/旧 fare 字符串、v2 全表字段、无票价零变化、
 * 坏行/未知枚举容错。fixtures 仍以 gtfs/mini 为基线,票价文件按 overrides 追加。
 */
class GtfsFareIngestorSpec {

    private val v1Files = mapOf(
        "fare_attributes.txt" to """
            fare_id,price,currency_type,payment_method,transfers,transfer_duration
            F_FULL,2.00,CNY,0,1,5400
            F_CHEAP,1.50,CNY,1,0,
        """.trimIndent() + "\n",
        "fare_rules.txt" to """
            fare_id,route_id,origin_id,destination_id,contains_id
            F_FULL,R1,,,
            F_CHEAP,R1,,,
            F_FULL,R2,,,
        """.trimIndent() + "\n",
    )

    private val v2Files = mapOf(
        "fare_media.txt" to """
            fare_media_id,fare_media_name,fare_media_type
            M1,交通卡,2
            M2,现金,0
        """.trimIndent() + "\n",
        "fare_products.txt" to """
            fare_product_id,fare_product_name,rider_category_id,fare_media_id,amount,currency
            P1,单程票,ADULT,M1,2.00,CNY
            P1,学生单程票,STUDENT,,1.00,CNY
        """.trimIndent() + "\n",
        "fare_leg_rules.txt" to """
            leg_group_id,network_id,from_area_id,to_area_id,from_timeframe_group_id,to_timeframe_group_id,fare_product_id,rule_priority
            G1,N1,A1,A2,TG1,,P1,
        """.trimIndent() + "\n",
        "fare_transfer_rules.txt" to """
            from_leg_group_id,to_leg_group_id,transfer_count,duration_limit,duration_limit_type,fare_transfer_type,fare_product_id
            G1,G1,1,3600,1,0,
            G1,G1,-1,,,2,P1
        """.trimIndent() + "\n",
        "fare_leg_join_rules.txt" to """
            from_network_id,to_network_id,from_stop_id,to_stop_id
            N1,N1,S2,S2
        """.trimIndent() + "\n",
        "areas.txt" to """
            area_id,area_name
            A1,一区
            A2,二区
        """.trimIndent() + "\n",
        "stop_areas.txt" to """
            area_id,stop_id
            A1,S1
            A2,S3
        """.trimIndent() + "\n",
        "networks.txt" to """
            network_id,network_name
            N1,城区
        """.trimIndent() + "\n",
        "route_networks.txt" to """
            network_id,route_id
            N1,R1
        """.trimIndent() + "\n",
        "rider_categories.txt" to """
            rider_category_id,rider_category_name,is_default_fare_category,eligibility_url
            ADULT,成人,1,
            STUDENT,学生,0,https://example.com/student
        """.trimIndent() + "\n",
        "timeframes.txt" to """
            timeframe_group_id,start_time,end_time,service_id
            TG1,06:00:00,10:00:00,WKDY
        """.trimIndent() + "\n",
    )

    private fun ingest(overrides: Map<String, String> = emptyMap()): GtfsStaticIndex =
        GtfsIngestor().ingest(SnapshotZip.mini(overrides)).getOrNull()!!

    @Test
    fun `无票价文件_索引票价表为null_旧fare字段保持null`() {
        val index = ingest()
        assertNull(index.fareTables)
        val detail = index.routeDetail(RouteId("R1"))!!
        assertTrue(detail.directions.all { it.fareInfo == null && it.fare == null })
    }

    @Test
    fun `v1_票价属性与规则_线路取最便宜票价并生成旧fare字符串`() {
        val index = ingest(v1Files)
        val tables = index.fareTables!!
        assertTrue(tables.hasV1)
        assertEquals(2, tables.v1Attributes.size)
        assertEquals(3, tables.v1Rules.size)
        assertTrue(tables.presentFiles.containsAll(v1Files.keys))

        val r1 = index.routeDetail(RouteId("R1"))!!
        assertEquals(2, r1.directions.size)
        r1.directions.forEach { d ->
            val info = d.fareInfo
            assertNotNull(info)
            assertEquals(1.5, info!!.amount!!, 0.0001)
            assertEquals("1.50", info.amountText)
            assertEquals("CNY", info.currency)
            assertEquals(FarePaymentMethod.BEFORE_BOARDING, info.paymentMethod)
            assertEquals(0, info.transfers)
            assertEquals("1.50 CNY", d.fare) // 旧 UI 兼容字符串
        }

        val r2 = index.routeDetail(RouteId("R2"))!!
        assertEquals(2.0, r2.directions.first().fareInfo!!.amount!!, 0.0001)
        assertEquals("2.00 CNY", r2.directions.first().fare)
        assertEquals(FarePaymentMethod.ON_BOARD, r2.directions.first().fareInfo!!.paymentMethod)
        assertEquals(90, r2.directions.first().fareInfo!!.transferDurationMinutes)
    }

    @Test
    fun `v2_全部表挂载且字段保真`() {
        val index = ingest(v2Files)
        val tables = index.fareTables!!
        assertTrue(tables.hasV2)
        assertTrue(!tables.hasV1)
        assertEquals(v2Files.keys.toSet(), tables.presentFiles)

        assertEquals(2, tables.media.size)
        assertEquals(2, tables.media.first().type)
        assertEquals(0, tables.media[1].type)
        assertEquals(2, tables.products.size)
        assertEquals(2.0, tables.products.first().amount!!, 0.0001)
        assertEquals("ADULT", tables.products.first().riderCategoryId)
        assertEquals(1.0, tables.products[1].amount!!, 0.0001)

        val leg = tables.legRules.single()
        assertEquals("G1", leg.legGroupId)
        assertEquals("N1", leg.networkId)
        assertEquals("A1", leg.fromAreaId)
        assertEquals("A2", leg.toAreaId)
        assertEquals("TG1", leg.fromTimeframeGroupId)
        assertNull(leg.toTimeframeGroupId)
        assertEquals("P1", leg.fareProductId)
        assertNull(leg.rulePriority)

        val transfer = tables.transferRules.first()
        assertEquals(1, transfer.transferCount)
        assertEquals(3600, transfer.durationLimitSeconds)
        assertEquals(1, transfer.durationLimitType)
        assertEquals(0, transfer.fareTransferType)
        assertNull(transfer.fareProductId)
        assertEquals(-1, tables.transferRules[1].transferCount)

        assertEquals("N1", tables.legJoinRules.single().fromNetworkId)
        assertEquals("S2", tables.legJoinRules.single().toStopId)
        assertEquals("一区", tables.areas.first().name)
        assertEquals(2, tables.stopAreas.size)
        assertEquals("城区", tables.networks.single().name)
        assertEquals("N1", tables.routeNetworks.single().networkId)
        assertEquals(2, tables.riderCategories.size)
        assertEquals(true, tables.riderCategories.first().isDefault)
        assertEquals("https://example.com/student", tables.riderCategories[1].eligibilityUrl)
        assertEquals(6 * 3600, tables.timeframes.single().startSeconds)
        assertEquals(10 * 3600, tables.timeframes.single().endSeconds)
        assertEquals("WKDY", tables.timeframes.single().serviceId)

        // v2 不写 v1 摘要:方向 fareInfo/fare 保持 null(报价由 FareEngine 提供)
        val detail = index.routeDetail(RouteId("R1"))!!
        assertTrue(detail.directions.all { it.fareInfo == null && it.fare == null })
    }

    @Test
    fun `票价行缺失必填字段或未知枚举_跳过或降级不崩`() {
        val overrides = mapOf(
            "fare_attributes.txt" to """
                fare_id,price,currency_type,payment_method,transfers,transfer_duration
                ,1.00,CNY,0,0,
                F_OK,2.00,CNY,9,9,abc
            """.trimIndent() + "\n",
            "fare_media.txt" to """
                fare_media_id,fare_media_name,fare_media_type
                M_BAD,未知介质,99
            """.trimIndent() + "\n",
            "fare_transfer_rules.txt" to """
                from_leg_group_id,to_leg_group_id,transfer_count,duration_limit,duration_limit_type,fare_transfer_type,fare_product_id
                G1,G1,0,-5,9,9,
            """.trimIndent() + "\n",
        )
        val index = ingest(overrides)
        val tables = index.fareTables!!
        assertEquals(1, tables.v1Attributes.size)
        val attr = tables.v1Attributes.single()
        assertEquals("F_OK", attr.fareId)
        assertNull(attr.paymentMethod) // 9 → 未知降级
        assertNull(attr.transfers)
        assertNull(attr.transferDurationSeconds)
        assertNull(tables.media.single().type)
        val transfer = tables.transferRules.single()
        assertNull(transfer.transferCount)
        assertNull(transfer.durationLimitSeconds)
        assertNull(transfer.durationLimitType)
        assertNull(transfer.fareTransferType)
    }

    @Test
    fun `票价表坏行超过阈值_Parse`() {
        val broken = mapOf(
            "fare_attributes.txt" to """
                fare_id,price,currency_type,payment_method,transfers,transfer_duration
                F1,2.00,CNY,0,1,5400
                bad,row
                also,bad
            """.trimIndent() + "\n",
        )
        val result = GtfsIngestor().ingest(SnapshotZip.mini(broken))
        assertTrue(result is TransitOutcome.Err)
    }
}
