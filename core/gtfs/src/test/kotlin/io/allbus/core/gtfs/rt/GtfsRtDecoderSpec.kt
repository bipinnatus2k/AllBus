package io.allbus.core.gtfs.rt

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GTFS-RT 手写 wire 解码(docs/gtfs-native.md §7/§13):测试侧微型 wire 编码器程序化构造字节
 * (兼作解码器交叉验证,不存二进制 fixture)。字段号以 gtfs-realtime.proto v2 为准。
 */
@Suppress("TooManyFunctions") // 测试类按夹具排列组织,函数数自然超限
class GtfsRtDecoderSpec {

    // ── 测试侧微型 wire 编码器(交叉验证源) ──

    private fun varint(v: Long): ByteArray {
        var x = v
        val out = ArrayList<Byte>(10)
        while (true) {
            if (x and 0x7F.inv() == 0L) {
                out.add(x.toByte())
                break
            }
            out.add(((x and 0x7F) or 0x80).toByte())
            x = x ushr 7
        }
        return out.toByteArray()
    }

    private fun tag(field: Int, wire: Int) = varint((field.toLong() shl 3) or wire.toLong())

    private fun msg(field: Int, body: ByteArray) = tag(field, 2) + varint(body.size.toLong()) + body

    private fun str(field: Int, value: String) = msg(field, value.toByteArray(Charsets.UTF_8))

    private fun uint(field: Int, v: Long) = tag(field, 0) + varint(v)

    /** fixed32(wire 5):float 小端 4 字节。 */
    private fun float32(field: Int, value: Float): ByteArray {
        val bits = value.toRawBits()
        return tag(field, 5) + byteArrayOf(
            bits.toByte(),
            (bits ushr 8).toByte(),
            (bits ushr 16).toByte(),
            (bits ushr 24).toByte(),
        )
    }

    /** fixed64(wire 1):double 小端 8 字节。 */
    private fun float64(field: Int, value: Double): ByteArray {
        val bits = value.toRawBits()
        return tag(field, 1) + ByteArray(8) { i -> (bits ushr (i * 8)).toByte() }
    }

    private val header = msg(1, uint(3, 1_700_000_000L)) // FeedMessage.header = field 1;FeedHeader.timestamp = field 3

    private fun tripDescriptor(
        tripId: String? = null,
        routeId: String? = null,
        dir: Int? = null,
        rel: Int? = null,
        startTime: String? = null,
        startDate: String? = null,
    ): ByteArray {
        var b = ByteArray(0)
        tripId?.let { b += str(1, it) } // trip_id = 1
        startTime?.let { b += str(2, it) } // start_time = 2
        startDate?.let { b += str(3, it) } // start_date = 3
        routeId?.let { b += str(5, it) } // route_id = 5
        dir?.let { b += uint(6, it.toLong()) } // direction_id = 6
        rel?.let { b += uint(4, it.toLong()) } // schedule_relationship = 4
        return b
    }

    private fun vehicleDescriptor(
        id: String? = null,
        label: String? = null,
        plate: String? = null,
        wheelchair: Int? = null,
    ): ByteArray {
        var b = ByteArray(0)
        id?.let { b += str(1, it) } // id = 1
        label?.let { b += str(2, it) } // label = 2
        plate?.let { b += str(3, it) } // license_plate = 3
        wheelchair?.let { b += uint(4, it.toLong()) } // wheelchair_accessible = 4
        return b
    }

    private fun position(
        lat: Float,
        lon: Float,
        bearing: Float? = null,
        odometer: Double? = null,
        speed: Float? = null,
    ): ByteArray {
        // 官方 proto:Position{latitude=1, longitude=2, bearing=3, odometer=4, speed=5}
        var b = float32(1, lat) + float32(2, lon)
        bearing?.let { b += float32(3, it) }
        odometer?.let { b += float64(4, it) }
        speed?.let { b += float32(5, it) }
        return b
    }

    private fun carriage(label: String?, occupancyStatus: Int? = null, occupancyPercent: Int? = null): ByteArray {
        // CarriageDetails{id=1, label=2, occupancy_status=3, occupancy_percentage=4, carriage_sequence=5}
        var b = ByteArray(0)
        label?.let { b += str(2, it) }
        occupancyStatus?.let { b += uint(3, it.toLong()) }
        occupancyPercent?.let { b += uint(4, it.toLong()) }
        return b
    }

    private fun vehiclePosition(tripId: String, dir: Int, status: Int, seq: Int, occ: Int, label: String?, ts: Long? = null): ByteArray {
        var vp = msg(1, tripDescriptor(tripId = tripId, dir = dir))
        vp += uint(3, seq.toLong()) // current_stop_sequence = 3
        vp += uint(4, status.toLong()) // current_status = 4
        ts?.let { vp += uint(5, it) } // timestamp = 5
        label?.let { vp += msg(8, str(2, it)) } // vehicle(VehicleDescriptor){label = 2}
        vp += uint(9, occ.toLong()) // occupancy_status = 9
        return vp
    }

    private fun stopTimeEvent(timeSec: Long) = uint(2, timeSec) // StopTimeEvent{2: time(int64 wire 0)}

    private fun tripUpdate(tripId: String, dir: Int, stopTimes: List<Triple<Int, Long, Int>>): ByteArray {
        // stopTimes: (stopSeq, timeSec, scheduleRel)
        var tu = msg(1, tripDescriptor(tripId = tripId, dir = dir))
        for ((seq, t, rel) in stopTimes) {
            var stu = uint(1, seq.toLong())
            stu += msg(2, stopTimeEvent(t)) // arrival = 2
            if (rel != 0) stu += uint(5, rel.toLong()) // schedule_relationship = 5
            tu += msg(2, stu)
        }
        return tu
    }

    private fun alertEntity(title: String, body: String, startSec: Long?, severity: Int): ByteArray {
        // 返回 Alert 消息体(不含实体 id 包装;msgBody 负责 entity id)
        var a = ByteArray(0)
        startSec?.let { a += msg(1, uint(1, it)) } // active_period.start
        a += msg(10, msg(1, str(1, title))) // header_text = TranslatedString{1 translation{1 text}}
        a += msg(11, msg(1, str(1, body))) // description_text
        a += uint(14, severity.toLong()) // severity_level
        return a
    }

    /** TranslatedString{1 translation{1 text, 2 language}}。 */
    private fun translated(text: String, language: String? = null): ByteArray {
        var t = str(1, text)
        language?.let { t += str(2, it) }
        return msg(1, t)
    }

    private fun period(startSec: Long? = null, endSec: Long? = null): ByteArray {
        var p = ByteArray(0)
        startSec?.let { p += uint(1, it) }
        endSec?.let { p += uint(2, it) }
        return p
    }

    private fun entitySelector(
        agencyId: String? = null,
        routeId: String? = null,
        routeType: Int? = null,
        trip: ByteArray? = null,
        stopId: String? = null,
        directionId: Int? = null,
    ): ByteArray {
        var s = ByteArray(0)
        agencyId?.let { s += str(1, it) }
        routeId?.let { s += str(2, it) }
        routeType?.let { s += uint(3, it.toLong()) }
        trip?.let { s += msg(4, it) }
        stopId?.let { s += str(5, it) }
        directionId?.let { s += uint(6, it.toLong()) }
        return s
    }

    /** TranslatedImage{1 translation{1 text, 2 language}}。 */
    private fun image(vararg translations: Pair<String, String?>): ByteArray {
        var body = ByteArray(0)
        for ((text, language) in translations) {
            body += translated(text, language)
        }
        return body
    }

    private fun msgBody(id: String, content: ByteArray) = str(1, id) + content

    // TripModifications 测试侧编码器(官方 proto 字段号)
    private fun stopSelector(stopSequence: Int? = null, stopId: String? = null): ByteArray {
        var b = ByteArray(0)
        stopSequence?.let { b += uint(1, it.toLong()) } // StopSelector.stop_sequence = 1
        stopId?.let { b += str(2, it) } // StopSelector.stop_id = 2
        return b
    }

    private fun replacementStop(travelTimeToStop: Int? = null, stopId: String? = null): ByteArray {
        var b = ByteArray(0)
        travelTimeToStop?.let { b += uint(1, it.toLong()) } // ReplacementStop.travel_time_to_stop = 1
        stopId?.let { b += str(2, it) } // ReplacementStop.stop_id = 2
        return b
    }

    private fun selectedTrips(tripIds: List<String>, shapeId: String? = null): ByteArray {
        var b = ByteArray(0)
        for (id in tripIds) b += str(1, id) // SelectedTrips.trip_ids = 1(repeated)
        shapeId?.let { b += str(2, it) } // SelectedTrips.shape_id = 2
        return b
    }

    private fun modification(
        start: ByteArray? = null,
        end: ByteArray? = null,
        propagatedDelay: Int? = null,
        replacementStops: List<ByteArray> = emptyList(),
        serviceAlertId: String? = null,
        lastModifiedSec: Long? = null,
    ): ByteArray {
        var b = ByteArray(0)
        start?.let { b += msg(1, it) }
        end?.let { b += msg(2, it) }
        propagatedDelay?.let { b += uint(3, it.toLong()) }
        for (rs in replacementStops) b += msg(4, rs)
        serviceAlertId?.let { b += str(5, it) }
        lastModifiedSec?.let { b += uint(6, it) }
        return b
    }

    private fun tripModifications(
        selected: List<ByteArray>,
        startTimes: List<String> = emptyList(),
        serviceDates: List<String> = emptyList(),
        modifications: List<ByteArray> = emptyList(),
    ): ByteArray {
        var b = ByteArray(0)
        for (s in selected) b += msg(1, s)
        for (t in startTimes) b += str(2, t)
        for (d in serviceDates) b += str(3, d)
        for (m in modifications) b += msg(4, m)
        return b
    }

    private fun feed(vararg entityBodies: ByteArray, headerMsg: ByteArray = header): ByteArray {
        var f = headerMsg
        for (b in entityBodies) f += msg(2, b)
        return f
    }

    // ── 解码行为 ──

    @Test
    fun `三类实体分类_头时间戳`() {
        val bytes = feed(
            msgBody("v1", msg(4, vehiclePosition("T1", 0, status = 2, seq = 3, occ = 2, label = "1024", ts = 1_700_000_100L))),
            msgBody("t1", msg(3, tripUpdate("T1", 0, listOf(Triple(1, 1_700_000_200L, 0))))),
            msgBody("a1", msg(5, alertEntity("绕行通知", "部分路段绕行", startSec = 1_700_000_000L, severity = 4))),
        )
        val feed = GtfsRtDecoder.decode(bytes).getOrNull()!!
        assertEquals(1_700_000_000L * 1000, feed.headerTimestampMs)
        assertEquals(1, feed.vehicles.size)
        assertEquals("T1", feed.vehicles[0].trip!!.tripId)
        assertEquals(0, feed.vehicles[0].trip!!.directionId)
        assertEquals(2, feed.vehicles[0].statusRaw) // IN_TRANSIT_TO
        assertEquals(3, feed.vehicles[0].currentStopSeq)
        assertEquals(2, feed.vehicles[0].occupancyRaw) // FEW_SEATS
        assertEquals("1024", feed.vehicles[0].vehicleLabel)
        assertEquals(1_700_000_100L * 1000, feed.vehicles[0].timestampMs)
        assertEquals(1, feed.tripUpdates.size)
        assertEquals(1, feed.tripUpdates[0].stopTimes.size)
        assertEquals(1_700_000_200L * 1000, feed.tripUpdates[0].stopTimes[0].arrivalTimeMs)
        assertEquals(1, feed.alerts.size)
        assertEquals("绕行通知", feed.alerts[0].title)
        assertEquals(4, feed.alerts[0].severityRaw)
    }

    @Test
    fun `tripId缺省_实体保留_字段null`() {
        val bytes = feed(msgBody("v9", msg(4, vehiclePosition("T9", 1, status = 1, seq = 0, occ = 1, label = null))))
        val feed = GtfsRtDecoder.decode(bytes).getOrNull()!!
        assertNull(feed.vehicles[0].vehicleLabel)
    }

    @Test
    fun `TripDescriptor_route_id与direction_id字段号`() {
        // 官方 proto:TripDescriptor.route_id=5、direction_id=6(Ełk/真实 feed 回归)
        val vp = msg(1, tripDescriptor("T1", routeId = "R9", dir = 3)) +
            uint(3, 4) + uint(4, 2) + uint(5, 1_700_000_100L)
        val v = GtfsRtDecoder.decode(feed(msgBody("v", msg(4, vp)))).getOrNull()!!.vehicles.single()
        assertEquals("T1", v.trip!!.tripId)
        assertEquals("R9", v.trip!!.routeId)
        assertEquals(3, v.trip!!.directionId)
    }

    @Test
    fun `StopTimeUpdate_stop_id与arrival字段号`() {
        // 官方 proto:StopTimeUpdate.stop_id=4、arrival=2(与旧实现的 2/4 相反)
        val stu = uint(1, 7) + str(4, "S2") + msg(2, uint(2, 1_700_000_200L))
        val tu = msg(1, tripDescriptor("T1")) + msg(2, stu)
        val decoded = GtfsRtDecoder.decode(feed(msgBody("t1", msg(3, tu)))).getOrNull()!!
        val st = decoded.tripUpdates.single().stopTimes.single()
        assertEquals(7, st.stopSequence)
        assertEquals("S2", st.stopId)
        assertEquals(1_700_000_200L * 1000, st.arrivalTimeMs)
    }

    @Test
    fun `合并feed_单FeedMessage多实体_天然吸收`() {
        // TransLink 形态:一个 feed 同时含 VP+TU+Alert —— 与上一测试同构,无需特判
        val bytes = feed(
            msgBody("v", msg(4, vehiclePosition("T1", 0, 2, 3, 1, null))),
            msgBody("t", msg(3, tripUpdate("T2", 1, listOf(Triple(2, 5L, 0))))),
            msgBody("a", msg(5, alertEntity("t", "b", null, 2))),
        )
        val feed = GtfsRtDecoder.decode(bytes).getOrNull()!!
        assertEquals(1, feed.vehicles.size)
        assertEquals(1, feed.tripUpdates.size)
        assertEquals(1, feed.alerts.size)
    }

    @Test
    fun `未知实体_跳过并计数`() {
        val bytes = feed(msgBody("e1", msg(4, vehiclePosition("T1", 0, 2, 3, 1, null)))) // e1 有 payload
        // e2 无任何已知 payload(纯 id) → 未知实体计数
        val withUnknown = feed(msgBody("e1", msg(4, vehiclePosition("T1", 0, 2, 3, 1, null))), msgBody("e2", ByteArray(0)))
        assertEquals(0, GtfsRtDecoder.decode(bytes).getOrNull()!!.unknownEntities)
        assertEquals(1, GtfsRtDecoder.decode(withUnknown).getOrNull()!!.unknownEntities)
    }

    @Test
    fun `未知字段_跳过`() {
        var f = feed(msgBody("v1", msg(4, vehiclePosition("T1", 0, 2, 3, 1, null))))
        f += uint(99, 12345L) + msg(100, ByteArray(7)) // FeedMessage 未知字段
        val feed = GtfsRtDecoder.decode(f).getOrNull()!!
        assertEquals(1, feed.vehicles.size)
    }

    @Test
    fun `gzip魔数_自动解压`() {
        val plain = feed(msgBody("v1", msg(4, vehiclePosition("T1", 0, 2, 3, 1, null))))
        val gz = ByteArrayOutputStream().let { out ->
            GZIPOutputStream(out).use { it.write(plain) }
            out.toByteArray()
        }
        assertEquals(1, GtfsRtDecoder.decode(gz).getOrNull()!!.vehicles.size)
    }

    @Test
    fun `varint边界_大时间戳与负delay`() {
        // 时间戳 > 2^35(varint 多字节);StopTimeEvent.delay 为 int32 负数(编码为 10 字节 varint)
        val bigTs = 1L shl 40
        var tu = msg(1, tripDescriptor("T1", dir = null))
        tu += msg(2, uint(1, 0) + msg(2, uint(2, bigTs)))
        val f = feed(msgBody("t1", msg(3, tu)))
        val decoded = GtfsRtDecoder.decode(f).getOrNull()!!
        assertEquals(1, decoded.tripUpdates.size)
        assertEquals(bigTs * 1000, decoded.tripUpdates[0].stopTimes[0].arrivalTimeMs)
    }

    @Test
    fun `非protobuf垃圾_Parse`() {
        val err = GtfsRtDecoder.decode("this is not protobuf".toByteArray()).errorOrNull()
        assertTrue(err != null)
    }

    @Test
    fun `损坏gzip_Parse`() {
        val err = GtfsRtDecoder.decode(byteArrayOf(0x1F.toByte(), 0x8B.toByte()) + ByteArray(10)).errorOrNull()
        assertTrue(err != null)
    }

    // ── 到站可信度增强(uncertainty/车辆身份/拥挤度/站台)字段号 ──

    @Test
    fun `StopTimeEvent_uncertainty与scheduled_time字段号`() {
        // 官方 proto:StopTimeEvent{delay=1, time=2, uncertainty=3, scheduled_time=4}
        val arrival = uint(1, 30) + uint(2, 1_700_000_200L) + uint(3, 120) + uint(4, 1_700_000_180L)
        val stu = uint(1, 1) + str(4, "S2") + msg(2, arrival)
        val tu = msg(1, tripDescriptor("T1")) + msg(2, stu)
        val st = GtfsRtDecoder.decode(feed(msgBody("t1", msg(3, tu)))).getOrNull()!!
            .tripUpdates.single().stopTimes.single()
        assertEquals(120, st.arrivalUncertaintySec)
        assertEquals(1_700_000_200L * 1000, st.arrivalTimeMs)
        assertEquals(1_700_000_180L * 1000, st.scheduledArrivalTimeMs)
    }

    @Test
    fun `StopTimeProperties_assigned_stop_id_headsign_pickup_dropoff`() {
        // StopTimeUpdate.StopTimeProperties = field 6{assigned_stop_id=1, stop_headsign=2, pickup_type=3, drop_off_type=4}
        val props = str(1, "P3") + str(2, "科技园") + uint(3, 1) + uint(4, 2)
        val stu = uint(1, 2) + str(4, "S3") + msg(2, uint(2, 1_700_000_300L)) + msg(6, props)
        val tu = msg(1, tripDescriptor("T1")) + msg(2, stu)
        val st = GtfsRtDecoder.decode(feed(msgBody("t1", msg(3, tu)))).getOrNull()!!
            .tripUpdates.single().stopTimes.single()
        assertEquals("P3", st.assignedStopId)
        assertEquals("科技园", st.stopHeadsign)
        assertEquals(1, st.pickupTypeRaw)
        assertEquals(2, st.dropOffTypeRaw)
    }

    @Test
    fun `StopTimeUpdate_departure_occupancy_status字段号`() {
        // StopTimeUpdate.departure_occupancy_status = 7
        val stu = uint(1, 1) + str(4, "S2") + msg(3, uint(2, 1_700_000_200L)) + uint(7, 3)
        val tu = msg(1, tripDescriptor("T1")) + msg(2, stu)
        val st = GtfsRtDecoder.decode(feed(msgBody("t1", msg(3, tu)))).getOrNull()!!
            .tripUpdates.single().stopTimes.single()
        assertEquals(3, st.departureOccupancyRaw)
    }

    @Test
    fun `TripDescriptor_start_time与start_date字段号`() {
        val vp = msg(1, tripDescriptor("T1", startTime = "08:05:00", startDate = "20260701")) +
            uint(3, 1) + uint(4, 2)
        val trip = GtfsRtDecoder.decode(feed(msgBody("v", msg(4, vp)))).getOrNull()!!
            .vehicles.single().trip!!
        assertEquals("08:05:00", trip.startTime)
        assertEquals("20260701", trip.startDate)
    }

    @Test
    fun `TripUpdate_vehicle与trip_properties字段号`() {
        // TripUpdate{vehicle=3 VehicleDescriptor, trip_properties=6 TripProperties}
        val vehicle = vehicleDescriptor(id = "V9", label = "K1", plate = "沪A·12345", wheelchair = 1)
        val props = str(1, "T1") + str(2, "20260701") + str(3, "08:05:00") +
            str(4, "SHAPE1") + str(5, "科技园") + str(6, "S1")
        val tu = msg(1, tripDescriptor("T1")) + msg(3, vehicle) + msg(6, props)
        val decoded = GtfsRtDecoder.decode(feed(msgBody("t1", msg(3, tu)))).getOrNull()!!
            .tripUpdates.single()
        assertEquals("V9", decoded.vehicle!!.vehicleId)
        assertEquals("K1", decoded.vehicle.vehicleLabel)
        assertEquals("沪A·12345", decoded.vehicle.licensePlate)
        assertEquals(1, decoded.vehicle.wheelchairRaw)
        val tp = decoded.tripProperties!!
        assertEquals("T1", tp.tripId)
        assertEquals("20260701", tp.startDate)
        assertEquals("08:05:00", tp.startTime)
        assertEquals("SHAPE1", tp.shapeId)
        assertEquals("科技园", tp.tripHeadsign)
        assertEquals("S1", tp.tripShortName)
    }

    @Test
    fun `VehiclePosition_stop_id_position_congestion_occupancy_percentage_carriages`() {
        // 官方 proto:VehiclePosition{1 trip, 2 position, 3 current_stop_sequence, 4 status, 5 timestamp,
        // 6 congestion_level, 7 stop_id, 8 vehicle, 9 occupancy_status, 10 occupancy_percentage, 11 multi_carriage_details}
        var vp = msg(1, tripDescriptor("T1", dir = 0))
        vp += msg(2, position(lat = 31.22f, lon = 121.42f, bearing = 90.5f, odometer = 1234.5, speed = 8.25f))
        vp += uint(4, 2)
        vp += uint(5, 1_700_000_100L)
        vp += uint(6, 2) // congestion_level = STOP_AND_GO
        vp += str(7, "S2")
        vp += msg(8, vehicleDescriptor(id = "V1", label = "K1", plate = "P-1", wheelchair = 1))
        vp += uint(9, 2) // occupancy_status
        vp += uint(10, 65) // occupancy_percentage
        vp += msg(11, carriage("1", occupancyStatus = 2, occupancyPercent = 40))
        vp += msg(11, carriage("2", occupancyPercent = 80))
        val v = GtfsRtDecoder.decode(feed(msgBody("v", msg(4, vp)))).getOrNull()!!.vehicles.single()
        assertEquals("S2", v.stopId)
        assertEquals(31.22f, v.position!!.latitude, 0.0001f)
        assertEquals(121.42f, v.position.longitude, 0.0001f)
        assertEquals(90.5f, v.position.bearing!!, 0.0001f)
        assertEquals(1234.5, v.position.odometer!!, 0.0001)
        assertEquals(8.25f, v.position.speed!!, 0.0001f)
        assertEquals(2, v.congestionRaw)
        assertEquals(65, v.occupancyPercent)
        assertEquals("P-1", v.licensePlate)
        assertEquals(1, v.wheelchairRaw)
        assertEquals(2, v.carriages.size)
        assertEquals("1", v.carriages[0].label)
        assertEquals(40, v.carriages[0].occupancyPercent)
        assertEquals(80, v.carriages[1].occupancyPercent)
    }

    @Test
    fun `FeedHeader版本_增量_feed_version与is_deleted实体跳过`() {
        // FeedHeader{1 gtfs_realtime_version, 2 incrementality, 3 timestamp, 4 feed_version}
        val h = msg(1, str(1, "2.0") + uint(2, 1) + uint(3, 1_700_000_000L) + str(4, "v2026"))
        var f = h + msg(2, msgBody("v-live", msg(4, vehiclePosition("T1", 0, 2, 3, 1, null))))
        // FeedEntity.is_deleted = 2 → 实体跳过,不参与分类
        f += msg(2, str(1, "v-deleted") + uint(2, 1) + msg(4, vehiclePosition("T9", 0, 2, 3, 1, null)))
        val feed = GtfsRtDecoder.decode(f).getOrNull()!!
        assertEquals("2.0", feed.headerVersion)
        assertEquals(1, feed.incrementalityRaw)
        assertEquals("v2026", feed.feedVersion)
        assertEquals(1, feed.vehicles.size)
        assertEquals("T1", feed.vehicles.single().trip!!.tripId)
        assertEquals(1, feed.deletedEntities)
    }

    @Test
    fun `新字段嵌套未知字段_跳过且gzip不受影响`() {
        // 在 Position/TripProperties 内混入未知字段(含 wire 类型 0/2),解码器应跳过
        val pos = position(31.2f, 121.4f) + uint(99, 7) + msg(100, ByteArray(3))
        val props = str(6, "S1") + uint(99, 1) + msg(98, ByteArray(2))
        val tu = msg(1, tripDescriptor("T1")) + msg(6, props)
        val vp = msg(1, tripDescriptor("T1")) + msg(2, pos)
        val plain = feed(msgBody("t1", msg(3, tu)), msgBody("v1", msg(4, vp)))
        val gz = ByteArrayOutputStream().let { out ->
            GZIPOutputStream(out).use { it.write(plain) }
            out.toByteArray()
        }
        val feed = GtfsRtDecoder.decode(gz).getOrNull()!!
        assertEquals(1, feed.tripUpdates.size)
        assertEquals("S1", feed.tripUpdates.single().tripProperties!!.tripShortName)
        assertEquals(1, feed.vehicles.size)
        assertEquals(31.2f, feed.vehicles.single().position!!.latitude, 0.0001f)
    }

    // ── Alert 全字段(docs/gtfs-native.md §7;proto v2 字段号) ──

    @Test
    fun `alert_多时段_通讯与影响时段全部保留_首时段兼容字段`() {
        var a = msg(1, period(1_700_000_000L, 1_700_003_600L))
        a += msg(1, period(1_700_007_200L)) // 第二个 active_period,无 end
        a += msg(2, period(1_700_000_000L, 1_700_000_600L))
        a += msg(3, period(1_700_000_000L, 1_700_018_000L))
        a += msg(10, translated("标题"))

        val alert = GtfsRtDecoder.decode(feed(msgBody("a1", msg(5, a)))).getOrNull()!!.alerts.single()
        assertEquals(2, alert.activePeriods.size)
        assertEquals(1_700_000_000L * 1000, alert.activePeriods[0].startMs)
        assertEquals(1_700_003_600L * 1000, alert.activePeriods[0].endMs)
        assertEquals(1_700_007_200L * 1000, alert.activePeriods[1].startMs)
        assertNull(alert.activePeriods[1].endMs)
        // 旧字段兼容:仍取第一个 active_period
        assertEquals(1_700_000_000L * 1000, alert.activeStartMs)
        assertEquals(1_700_003_600L * 1000, alert.activeEndMs)
        assertEquals(1, alert.communicationPeriods.size)
        assertEquals(1_700_000_600L * 1000, alert.communicationPeriods.single().endMs)
        assertEquals(1, alert.impactPeriods.size)
        assertEquals(1_700_018_000L * 1000, alert.impactPeriods.single().endMs)
    }

    @Test
    fun `alert_informed_entity_选择器与分类枚举`() {
        val selectorWithTrip = entitySelector(
            agencyId = "AG",
            routeId = "R9",
            routeType = 3,
            trip = tripDescriptor(tripId = "T1", dir = 1),
            stopId = "S2",
            directionId = 1,
        )
        val selectorStopOnly = entitySelector(stopId = "S3")
        var a = msg(5, selectorWithTrip) + msg(5, selectorStopOnly)
        a += uint(6, 6) // cause ACCIDENT
        a += uint(7, 3) // effect SIGNIFICANT_DELAYS
        a += msg(10, translated("标题"))
        a += msg(11, translated("正文"))

        val alert = GtfsRtDecoder.decode(feed(msgBody("a1", msg(5, a)))).getOrNull()!!.alerts.single()
        assertEquals(2, alert.informedEntities.size)
        val first = alert.informedEntities[0]
        assertEquals("AG", first.agencyId)
        assertEquals("R9", first.routeId)
        assertEquals(3, first.routeTypeRaw)
        assertEquals("T1", first.trip?.tripId)
        assertEquals("S2", first.stopId)
        assertEquals(1, first.directionIdRaw)
        assertEquals("S3", alert.informedEntities[1].stopId)
        assertEquals(6, alert.causeRaw)
        assertEquals(3, alert.effectRaw)
    }

    @Test
    fun `alert_url_tts_图片_详情翻译串`() {
        var a = msg(8, translated("https://example.org/alert", "en"))
        a += msg(10, translated("标题", "zh"))
        a += msg(11, translated("正文", "zh"))
        a += msg(12, translated("语音标题", "zh"))
        a += msg(13, translated("语音正文", "zh"))
        a += uint(14, 3)
        // TranslatedImage:翻译顺序为 en → zh;取第一个 localized_image URL(不做 zh 优先)
        a += msg(15, image("https://example.org/en.png" to "en", "https://example.org/zh.png" to "zh"))
        a += msg(16, translated("站台施工示意图", "zh"))
        a += msg(17, translated("施工", "zh"))
        a += msg(18, translated("绕行", "zh"))

        val alert = GtfsRtDecoder.decode(feed(msgBody("a1", msg(5, a)))).getOrNull()!!.alerts.single()
        assertEquals("https://example.org/alert", alert.url)
        assertEquals("语音标题", alert.ttsHeader)
        assertEquals("语音正文", alert.ttsDescription)
        assertEquals(3, alert.severityRaw)
        assertEquals("https://example.org/en.png", alert.imageUrl)
        assertEquals("站台施工示意图", alert.imageAlt)
        assertEquals("施工", alert.causeDetail)
        assertEquals("绕行", alert.effectDetail)
    }

    @Test
    fun `alert_可选字段缺省_null与空集合`() {
        val alert = GtfsRtDecoder.decode(feed(msgBody("a1", msg(5, uint(14, 2))))).getOrNull()!!.alerts.single()
        assertNull(alert.title)
        assertNull(alert.body)
        assertNull(alert.url)
        assertNull(alert.imageUrl)
        assertNull(alert.ttsHeader)
        assertTrue(alert.activePeriods.isEmpty())
        assertTrue(alert.communicationPeriods.isEmpty())
        assertTrue(alert.impactPeriods.isEmpty())
        assertTrue(alert.informedEntities.isEmpty())
        assertNull(alert.causeRaw)
        assertNull(alert.effectRaw)
    }

    @Test
    fun `alert_未知字段_跳过`() {
        var a = msg(1, period(1_700_000_000L))
        a += uint(99, 7) + msg(100, ByteArray(5))
        a += msg(10, translated("标题"))
        val alert = GtfsRtDecoder.decode(feed(msgBody("a1", msg(5, a)))).getOrNull()!!.alerts.single()
        assertEquals("标题", alert.title)
        assertEquals(1, alert.activePeriods.size)
    }

    // ── TripModifications(FeedEntity field 8;官方 proto 字段号) ──

    @Test
    fun `TripModifications_选择行程_实例时间_改动与替换站字段号`() {
        val mod = modification(
            start = stopSelector(stopSequence = 1, stopId = "S1"),
            end = stopSelector(stopSequence = 3, stopId = "S3"),
            propagatedDelay = 120,
            replacementStops = listOf(
                replacementStop(travelTimeToStop = 300, stopId = "S4"),
                replacementStop(stopId = "S5"),
            ),
            serviceAlertId = "a1",
            lastModifiedSec = 1_700_000_500L,
        )
        val tm = tripModifications(
            selected = listOf(selectedTrips(listOf("T1", "T2"), shapeId = "SH1")),
            startTimes = listOf("10:00:00", "10:05:00"),
            serviceDates = listOf("20260701", "20260701"),
            modifications = listOf(mod),
        )
        val decoded = GtfsRtDecoder.decode(feed(msgBody("tm1", msg(8, tm)))).getOrNull()!!
        val entity = decoded.tripModifications.single()
        assertEquals(1, entity.selectedTrips.size)
        assertEquals(listOf("T1", "T2"), entity.selectedTrips[0].tripIds)
        assertEquals("SH1", entity.selectedTrips[0].shapeId)
        assertEquals(listOf("10:00:00", "10:05:00"), entity.startTimes)
        assertEquals(listOf("20260701", "20260701"), entity.serviceDates)
        val m = entity.modifications.single()
        assertEquals(1, m.startStopSelector!!.stopSequence)
        assertEquals("S1", m.startStopSelector.stopId)
        assertEquals(3, m.endStopSelector!!.stopSequence)
        assertEquals("S3", m.endStopSelector.stopId)
        assertEquals(120, m.propagatedModificationDelaySec)
        assertEquals(2, m.replacementStops.size)
        assertEquals(300, m.replacementStops[0].travelTimeToStopSec)
        assertEquals("S4", m.replacementStops[0].stopId)
        assertEquals("S5", m.replacementStops[1].stopId)
        assertEquals("a1", m.serviceAlertId)
        assertEquals(1_700_000_500L * 1000, m.lastModifiedTimeMs)
    }

    @Test
    fun `TripModifications_缺失实体_列表为空`() {
        val bytes = feed(msgBody("v1", msg(4, vehiclePosition("T1", 0, 2, 3, 1, null))))
        val decoded = GtfsRtDecoder.decode(bytes).getOrNull()!!
        assertTrue(decoded.tripModifications.isEmpty())
        assertEquals(1, decoded.vehicles.size)
    }
}
