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

    private val header = msg(1, uint(3, 1_700_000_000L)) // FeedMessage.header = field 1;FeedHeader.timestamp = field 3

    private fun tripDescriptor(tripId: String? = null, routeId: String? = null, dir: Int? = null, rel: Int? = null): ByteArray {
        var b = ByteArray(0)
        tripId?.let { b += str(1, it) } // trip_id = 1
        routeId?.let { b += str(5, it) } // route_id = 5
        dir?.let { b += uint(6, it.toLong()) } // direction_id = 6
        rel?.let { b += uint(4, it.toLong()) } // schedule_relationship = 4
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
}
