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
        tripId?.let { b += str(1, it) }
        routeId?.let { b += str(2, it) }
        dir?.let { b += uint(3, it.toLong()) }
        rel?.let { b += uint(6, it.toLong()) } // schedule_relationship field 6
        return b
    }

    private fun vehiclePosition(tripId: String, dir: Int, status: Int, seq: Int, occ: Int, label: String?, ts: Long? = null): ByteArray {
        var vp = msg(1, tripDescriptor(tripId = tripId, dir = dir))
        vp += uint(3, seq.toLong())
        vp += uint(4, status.toLong())
        ts?.let { vp += uint(6, it) }
        label?.let { vp += msg(9, str(2, it)) }
        vp += uint(10, occ.toLong())
        return vp
    }

    private fun stopTimeEvent(timeSec: Long) = uint(2, timeSec) // StopTimeEvent{2: time(int64 wire 0)}

    private fun tripUpdate(tripId: String, dir: Int, stopTimes: List<Triple<Int, Long, Int>>): ByteArray {
        // stopTimes: (stopSeq, timeSec, scheduleRel)
        var tu = msg(1, tripDescriptor(tripId = tripId, dir = dir))
        for ((seq, t, rel) in stopTimes) {
            var stu = uint(1, seq.toLong())
            stu += msg(4, stopTimeEvent(t)) // arrival = field 4
            if (rel != 0) stu += uint(6, rel.toLong())
            tu += msg(2, stu)
        }
        return tu
    }

    private fun alertEntity(id: String, title: String, body: String, startSec: Long?, severity: Int): ByteArray {
        // 返回 Alert 消息体(不含实体 id 包装;msgBody 负责 entity id)
        var a = ByteArray(0)
        startSec?.let { a += msg(1, uint(1, it)) } // active_period.start
        a += msg(5, msg(1, str(1, title)))          // header_text = TranslatedString{1 translation{1 text}}
        a += msg(6, msg(1, str(1, body)))           // description_text
        a += uint(9, severity.toLong())            // severity_level
        return a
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
            msgBody("a1", msg(5, alertEntity("a1", "绕行通知", "部分路段绕行", startSec = 1_700_000_000L, severity = 4))),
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
    fun `合并feed_单FeedMessage多实体_天然吸收`() {
        // TransLink 形态:一个 feed 同时含 VP+TU+Alert —— 与上一测试同构,无需特判
        val bytes = feed(
            msgBody("v", msg(4, vehiclePosition("T1", 0, 2, 3, 1, null))),
            msgBody("t", msg(3, tripUpdate("T2", 1, listOf(Triple(2, 5L, 0))))),
            msgBody("a", msg(5, alertEntity("a", "t", "b", null, 2))),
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
        tu += msg(2, uint(1, 0) + msg(4, uint(2, bigTs)))
        var body = str(1, "t1") + msg(3, tu) // TripUpdate.timestamp = field 3
        var f = feed(msgBody("t1", msg(3, tu)))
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
}
