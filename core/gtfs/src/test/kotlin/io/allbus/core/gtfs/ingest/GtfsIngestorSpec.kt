package io.allbus.core.gtfs.ingest

import io.allbus.core.gtfs.index.GtfsStaticIndex
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 摄入与索引(docs/gtfs-native.md §7/§17):mini feed 是 :fixtures/gtfs/mini 的唯一事实源。
 * 覆盖:众数 pattern、direction_id 缺失派生、seq==下标、first/last 跨夜、例外日、
 * 过滤下推、嵌套根目录、shapes/transfers 整跳、重复 route_id Parse、跨夜时刻表。
 */
@Suppress("TooManyFunctions") // 测试类按夹具排列组织,函数数自然超限
class GtfsIngestorSpec {

    private val miniFiles = listOf(
        "agency.txt", "feed_info.txt", "routes.txt", "stops.txt", "trips.txt",
        "stop_times.txt", "calendar.txt", "calendar_dates.txt", "shapes.txt",
    )

    /** 从 classpath gtfs/mini 打包 zip;overrides 追加/替换行;omit 排除文件;rootPrefix 嵌套目录。 */
    private fun zip(
        overrides: Map<String, String> = emptyMap(),
        omit: Set<String> = emptySet(),
        rootPrefix: String = "",
    ): java.util.zip.ZipFile = SnapshotZip.mini(overrides, omit, rootPrefix)

    private fun readResource(name: String): String = SnapshotZip.readResource(name)

    private fun ingest(
        overrides: Map<String, String> = emptyMap(),
        omit: Set<String> = emptySet(),
        rootPrefix: String = "",
        includeRouteTypes: Set<Int> = emptySet(),
    ): GtfsStaticIndex {
        val result = GtfsIngestor().ingest(zip(overrides, omit, rootPrefix), includeRouteTypes = includeRouteTypes)
        return result.getOrNull()!!
    }

    private fun errorOf(overrides: Map<String, String> = emptyMap()): String {
        val result = GtfsIngestor().ingest(zip(overrides = overrides))
        return (result as? io.allbus.core.model.TransitOutcome.Err)?.error?.message
            ?: error("期望 Parse 错误,实际: $result")
    }

    // ── 摄入与索引 ──

    @Test
    fun `摄入_mini_feed_元信息`() {
        val index = ingest()
        assertEquals(ZoneId.of("Asia/Shanghai"), index.feedInfo.timezone)
        assertEquals("mini-2026-07-01", index.feedInfo.feedVersion)
        assertEquals("示例公交", index.feedInfo.agencyName)
        assertEquals(2, index.feedInfo.routeCount)
        assertEquals(6, index.feedInfo.stopCount) // S0 车站与 S1-S5 全部保留(location_type 0..4)
        assertEquals(6, index.feedInfo.tripCount)
    }

    @Test
    fun `线路目录与过滤`() {
        val index = ingest()
        val all = index.routes(null)
        assertEquals(2, all.size)
        assertTrue(all.any { it.id.raw == "R1" && it.name == "1" && it.longName == "示例快线" })
        assertTrue(all.any { it.id.raw == "R2" && it.name == "2" })
        assertEquals(1, index.routes("示例快线").size)
        assertEquals(1, index.routes("1").size)
        assertEquals(0, index.routes("不存在").size)
    }

    @Test
    fun `线路详情_全部方向_众数pattern_seq等于下标`() {
        val index = ingest()
        val detail = index.routeDetail(io.allbus.core.model.RouteId("R1"))!!
        assertEquals(2, detail.directions.size)
        val dir0 = detail.directions.first { it.id.raw == "0" }
        // 众数 pattern:T1/T2/T6 = S1,S2,S3(×3) > T3 变体(×1);station S0/上客点 S5 不在
        assertEquals(listOf("S1", "S2", "S3"), dir0.stops.map { it.stopId.raw })
        dir0.stops.forEachIndexed { i, s -> assertEquals(i, s.seq) }
        assertEquals("东广场", dir0.name) // 方向内最常见 headsign
        assertEquals(java.time.LocalTime.of(8, 0), dir0.firstBus) // 众数 trip 首站 min(T1 08:00)
        assertEquals(java.time.LocalTime.of(1, 0), dir0.lastBus) // max(T6 25:00 归一)
        val dir1 = detail.directions.first { it.id.raw == "1" }
        assertEquals(listOf("S3", "S2", "S1"), dir1.stops.map { it.stopId.raw })
        assertEquals("西广场", dir1.name)
        assertEquals(java.time.LocalTime.of(9, 0), dir1.firstBus)
    }

    @Test
    fun `direction_id 缺失_按headsign分组派生`() {
        val index = ingest()
        val detail = index.routeDetail(io.allbus.core.model.RouteId("R2"))!!
        assertEquals(1, detail.directions.size)
        assertEquals("0", detail.directions[0].id.raw) // 单组派生 0
        assertEquals("火车站", detail.directions[0].name) // headsign 兜底为方向名
    }

    @Test
    fun `direction_id与headsign均缺失_按pattern走向派生双向`() {
        // 真实 feed 形态(MZK Ełk):trips 无 direction_id/headsign,正反 pattern 起点互为对方终点
        val trips = """
            trip_id,route_id,direction_id,trip_headsign,service_id
            T1,R1,,,WKDY
            T2,R1,,,WKDY
            T3,R1,,,WKDY
            T6,R1,,,WKDY
            T4,R1,,,WKDY
            T5,R2,,,WKDY
        """.trimIndent() + "\n"
        val index = ingest(overrides = mapOf("trips.txt" to trips))
        val detail = index.routeDetail(io.allbus.core.model.RouteId("R1"))!!
        assertEquals(setOf("0", "1"), detail.directions.map { it.id.raw }.toSet())
        val dir0 = detail.directions.first { it.id.raw == "0" }
        val dir1 = detail.directions.first { it.id.raw == "1" }
        assertEquals(listOf("S1", "S2", "S3"), dir0.stops.map { it.stopId.raw })
        assertEquals(listOf("S3", "S2", "S1"), dir1.stops.map { it.stopId.raw })
        // 单一 pattern 的 R2 不应凭空多出方向
        assertEquals(1, index.routeDetail(io.allbus.core.model.RouteId("R2"))!!.directions.size)
    }

    @Test
    fun `站点搜索_名称子串_携带线路`() {
        val index = ingest()
        val hits = index.stops("广场")
        assertEquals(2, hits.size)
        assertTrue(hits.all { it.id.raw == "S1" || it.id.raw == "S3" })
        val s2 = index.stops("市政府").single()
        assertTrue(s2.routeIds.any { it.raw == "R1" })
    }

    @Test
    fun `routesServing_按众数pattern`() {
        val index = ingest()
        val serving = index.routesServing(io.allbus.core.model.StopId("S2"))
        // R1 双方向经 S2;R2 pattern 是 S1,S3 不经
        assertEquals(listOf("R1", "R1"), serving.map { it.routeId.raw })
        assertEquals(setOf("0", "1"), serving.map { it.directionId.raw }.toSet())
    }

    @Test
    fun `时刻表_窗口过滤_排序_limit`() {
        val index = ingest()
        val now = Instant.parse("2026-07-01T00:00:00Z") // 07-01 08:00+08(周三,运行)
        val deps = index.scheduledDepartures(
            io.allbus.core.model.StopId("S2"),
            now,
            Duration.ofHours(3),
            limit = 10,
        )
        // T1 08:10 / T2 08:15 / T3 08:40(+08) dir0;T4 09:10 dir1;T6 25:10 超窗
        assertEquals(4, deps.size)
        assertEquals("R1", deps[0].route.id.raw)
        assertEquals("0", deps[0].directionId.raw)
        assertEquals(Instant.parse("2026-07-01T00:10:00Z"), deps[0].at)
        assertEquals("1", deps[3].directionId.raw)
        assertEquals(2, index.scheduledDepartures(io.allbus.core.model.StopId("S2"), now, Duration.ofHours(3), limit = 2).size)
    }

    @Test
    fun `跨夜时刻_服务日D的25点归一到D加1`() {
        val index = ingest()
        val now = Instant.parse("2026-07-01T16:30:00Z") // 07-02 00:30+08
        val deps = index.scheduledDepartures(io.allbus.core.model.StopId("S1"), now, Duration.ofHours(2), limit = 10)
        // T6 S1 25:00 于服务日 07-01 → 07-02 01:00+08 = 16:30+2h 窗口内
        assertEquals(1, deps.size)
        assertEquals("T6 所在线路 R1", "R1", deps[0].route.id.raw)
        assertEquals(Instant.parse("2026-07-01T17:00:00Z"), deps[0].at)
    }

    @Test
    fun `例外日停运_无时刻`() {
        val index = ingest()
        val now = Instant.parse("2026-07-02T23:50:00Z") // 07-03 07:50+08,例外删除
        val deps = index.scheduledDepartures(io.allbus.core.model.StopId("S2"), now, Duration.ofMinutes(90), limit = 10)
        assertEquals(0, deps.size)
    }

    // ── frequencies.txt:解析 / 窗口展开 / 首末站偏移 / 模板班次抑制 / 能力摘要 ──

    private val frequencies = """
        trip_id,start_time,end_time,headway_secs,exact_times
        T1,06:00:00,07:00:00,300,1
        T5,10:00:00,12:00:00,600,0
        T6,25:00:00,26:00:00,1800,0
        UNKNOWN,10:00:00,12:00:00,600,0
        T2,10:00:00,10:00:00,600,0
        T3,10:00:00,11:00:00,0,0
    """.trimIndent() + "\n"

    private fun frequencyIndex(): GtfsStaticIndex =
        ingest(overrides = mapOf("frequencies.txt" to frequencies))

    @Test
    fun `frequencies解析_方向级headway摘要_非法行跳过`() {
        val index = frequencyIndex()
        assertTrue(index.hasFrequencies)

        val r2 = index.routeDetail(io.allbus.core.model.RouteId("R2"))!!.directions.single()
        // 单一 headway:headwaySeconds 可供 UI 直接展示,min/max 同时保留
        assertEquals(600, r2.frequency!!.headwaySeconds)
        assertEquals(600, r2.frequency!!.headwayMinSeconds)
        assertEquals(600, r2.frequency!!.headwayMaxSeconds)

        val r1dir0 = index.routeDetail(io.allbus.core.model.RouteId("R1"))!!
            .directions.first { it.id.raw == "0" }
        // T1 300s + T6 1800s → 区间制(min/max),无单一 headway
        assertEquals(300, r1dir0.frequency!!.headwayMinSeconds)
        assertEquals(1800, r1dir0.frequency!!.headwayMaxSeconds)
        assertNull(r1dir0.frequency!!.headwaySeconds)

        val r1dir1 = index.routeDetail(io.allbus.core.model.RouteId("R1"))!!
            .directions.first { it.id.raw == "1" }
        assertNull(r1dir1.frequency) // T4 无频率行

        // 未知 trip / end<=start / headway<=0 全部跳过:只有 3 条有效频率行
        assertEquals(3, index.frequencies.size)
    }

    @Test
    fun `频率窗口展开_按headway与首站偏移生成班次`() {
        val index = frequencyIndex()
        val now = Instant.parse("2026-07-01T01:55:00Z") // 07-01 09:55+08
        val s1 = index.scheduledDepartures(
            io.allbus.core.model.StopId("S1"),
            now,
            Duration.ofMinutes(40),
            limit = 10,
        )
        // T5 10:00 / 10:10 / 10:20 / 10:30(10:40 超窗);T5 模板 09:30 已被抑制
        assertEquals(4, s1.size)
        assertTrue(s1.all { it.route.id.raw == "R2" })
        assertEquals(Instant.parse("2026-07-01T02:00:00Z"), s1[0].at)
        assertTrue(s1.all { it.frequency?.headwaySeconds == 600 })

        // S3 相对首站 +600s:T5 只在 10:10 / 10:20 / 10:30 出现
        val s3 = index.scheduledDepartures(
            io.allbus.core.model.StopId("S3"),
            now,
            Duration.ofMinutes(40),
            limit = 10,
        )
        assertEquals(listOf("2026-07-01T02:10:00Z", "2026-07-01T02:20:00Z", "2026-07-01T02:30:00Z"), s3.map { it.at.toString() })
        assertTrue(s3.all { it.frequency?.headwaySeconds == 600 })
    }

    @Test
    fun `频率窗口_end独占_跨24点时间生效`() {
        val index = frequencyIndex()
        // 11:50+08 起 20 分钟:11:50 在窗内,12:00 == end 被排除
        val boundary = index.scheduledDepartures(
            io.allbus.core.model.StopId("S1"),
            Instant.parse("2026-07-01T03:50:00Z"),
            Duration.ofMinutes(20),
            limit = 10,
        )
        assertEquals(1, boundary.size)
        assertEquals(Instant.parse("2026-07-01T03:50:00Z"), boundary[0].at)

        // T6 频率窗口 25:00-26:00(服务日 07-01)→ 07-02 01:00 / 01:30+08
        val late = index.scheduledDepartures(
            io.allbus.core.model.StopId("S1"),
            Instant.parse("2026-07-01T16:30:00Z"),
            Duration.ofHours(2),
            limit = 10,
        )
        assertEquals(listOf("2026-07-01T17:00:00Z", "2026-07-01T17:30:00Z"), late.map { it.at.toString() })
        assertTrue(late.all { it.frequency?.headwaySeconds == 1800 })
    }

    @Test
    fun `频率班次抑制模板时刻_hasDeparture语义一致`() {
        val index = frequencyIndex()
        // 09:30-09:50+08:T5 模板 S3 09:40 被频率行抑制,窗内无其它班次
        val s3 = index.scheduledDepartures(
            io.allbus.core.model.StopId("S3"),
            Instant.parse("2026-07-01T01:30:00Z"),
            Duration.ofMinutes(20),
            limit = 10,
        )
        assertEquals(0, s3.size)

        assertTrue(
            index.hasDeparture(
                io.allbus.core.model.StopId("S1"),
                Instant.parse("2026-07-01T01:55:00Z"),
                Duration.ofMinutes(10),
            ),
        )
        assertFalse(
            index.hasDeparture(
                io.allbus.core.model.StopId("S1"),
                Instant.parse("2026-07-01T01:00:00Z"),
                Duration.ofMinutes(10),
            ),
        )
    }

    // ── 过滤下推 / 包结构容错 ──

    @Test
    fun `include_routeTypes下推_R2整线剔除`() {
        val index = ingest(includeRouteTypes = setOf(3))
        assertEquals(1, index.routes(null).size)
        assertNull(index.routeDetail(io.allbus.core.model.RouteId("R2")))
        // R2 的行程已剔除:routesServing 不再包含 R2 线路
        val serving = index.routesServing(io.allbus.core.model.StopId("S1")).map { it.routeId.raw }.toSet()
        assertTrue("R2" !in serving)
    }

    @Test
    fun `嵌套根目录_自动定位`() {
        val index = ingest(rootPrefix = "google_transit/")
        assertEquals(2, index.feedInfo.routeCount)
    }

    @Test
    fun `shapes_transfers缺失_不影响摄入`() {
        val index = ingest(omit = setOf("shapes.txt"))
        assertEquals(2, index.feedInfo.routeCount)
    }

    @Test
    fun `日历缺失_摄入成功_时刻表为空`() {
        val index = ingest(omit = setOf("calendar.txt", "calendar_dates.txt"))
        val deps = index.scheduledDepartures(
            io.allbus.core.model.StopId("S2"),
            Instant.parse("2026-07-01T00:00:00Z"),
            Duration.ofHours(3),
            limit = 10,
        )
        assertEquals(0, deps.size)
        assertEquals(2, index.feedInfo.routeCount)
    }

    @Test
    fun `routes_txt缺失_Parse`() {
        val result = GtfsIngestor().ingest(zip(omit = setOf("routes.txt")))
        assertTrue(result.errorOrNull() != null)
    }

    @Test
    fun `重复route_id_Parse`() {
        val err =
            errorOf(
                overrides = mapOf(
                    "routes.txt" to "route_id,agency_id,route_short_name,route_long_name,route_type\nR1,DAX,1,示例快线,3\nR1,DAX,9,重复,3\n",
                ),
            )
        assertTrue(err.contains("R1"))
    }

    @Test
    fun `zip超限_Parse`() {
        val tiny = IngestLimits(maxZipBytes = 10, maxIndexBytes = 150_000_000)
        val result = tiny.let { GtfsIngestor(it).ingest(zip()) }
        assertTrue(result.errorOrNull() != null)
    }

    @Test
    fun `索引超限_Parse`() {
        val tiny = IngestLimits(maxZipBytes = 200_000_000, maxIndexBytes = 10)
        val result = GtfsIngestor(tiny).ingest(zip())
        assertTrue(result.errorOrNull() != null)
    }

    @Test
    fun `未知trip的stop_times行_跳过不崩`() {
        val index = ingest(overrides = mapOf("stop_times.txt" to readResource("stop_times.txt") + "T999,08:00:00,08:00:00,S1,0\n"))
        assertEquals(6, index.feedInfo.tripCount)
    }

    // ── 站点层级 / 路径 / 楼层 ──

    @Test
    fun `全部location_type收录_扩展字段解析`() {
        val index = StationHierarchyFixtures.index()
        assertEquals(9, index.feedInfo.stopCount)

        val station = index.stopByRawId(io.allbus.core.model.StopId("S0"))!!
        assertEquals(io.allbus.core.model.StopLocationType.STATION, station.locationType)
        assertNull(station.parentStationId)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE, station.wheelchairBoarding)

        val platform = index.stopByRawId(io.allbus.core.model.StopId("S1"))!!
        assertEquals(io.allbus.core.model.StopLocationType.STOP, platform.locationType)
        assertEquals(io.allbus.core.model.StopId("S0"), platform.parentStationId)
        assertEquals("A", platform.platformCode)
        assertEquals("1001", platform.stopCode)
        assertEquals("东侧广场", platform.description)
        assertEquals("https://example.org/s1", platform.url)
        assertEquals("东广场", platform.ttsName)
        assertEquals("zone-a", platform.zoneId)
        assertEquals("L1", platform.levelId)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE, platform.wheelchairBoarding)
        assertEquals(
            io.allbus.core.model.WheelchairAccessibility.NOT_ACCESSIBLE,
            index.stopByRawId(io.allbus.core.model.StopId("S2"))!!.wheelchairBoarding,
        )

        assertEquals(
            io.allbus.core.model.StopLocationType.ENTRANCE,
            index.stopByRawId(io.allbus.core.model.StopId("E1"))!!.locationType,
        )
        assertEquals(
            io.allbus.core.model.StopLocationType.GENERIC_NODE,
            index.stopByRawId(io.allbus.core.model.StopId("N1"))!!.locationType,
        )
        assertEquals(
            io.allbus.core.model.StopLocationType.BOARDING_AREA,
            index.stopByRawId(io.allbus.core.model.StopId("S5"))!!.locationType,
        )
    }

    @Test
    fun `parent_station未知_保留原始id回退`() {
        val index = StationHierarchyFixtures.index()
        val orphan = index.stopByRawId(io.allbus.core.model.StopId("P9"))!!
        assertEquals(io.allbus.core.model.StopId("MISSING"), orphan.parentStationId)
        val info = index.stationDetail(io.allbus.core.model.StopId("P9"))!!
        assertEquals(io.allbus.core.model.StopId("P9"), info.station.id)
        assertTrue(info.platforms.isEmpty())
    }

    @Test
    fun `站点搜索_包含stop_code_车站与站台都可搜`() {
        val index = StationHierarchyFixtures.index()
        assertEquals("S1", index.stops("1001").single().id.raw)
        val station = index.stops("枢纽").single()
        assertEquals("S0", station.id.raw)
        assertEquals(io.allbus.core.model.StopLocationType.STATION, station.locationType)
        // 去重语义不变:同名/同编号只出现一次
        assertEquals(1, index.stops("1001").count { it.id.raw == "S1" })
    }

    @Test
    fun `pattern携带父站_站台码_站牌号_层级与无障碍`() {
        val index = StationHierarchyFixtures.index()
        val stop = index.routeDetail(io.allbus.core.model.RouteId("R1"))!!
            .directions.first { it.id.raw == "0" }
            .stops.first { it.stopId.raw == "S1" }
        assertEquals(io.allbus.core.model.StopId("S0"), stop.parentStationId)
        assertEquals("A", stop.platformCode)
        assertEquals("1001", stop.stopCode)
        assertEquals(io.allbus.core.model.StopLocationType.STOP, stop.locationType)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE, stop.wheelchairBoarding)
    }

    @Test
    fun `pathways_levels缺失_解析为空`() {
        val index = StationHierarchyFixtures.index(parentStation = false)
        val info = index.stationDetail(io.allbus.core.model.StopId("S1"))!!
        assertTrue(info.pathways.isEmpty())
        assertTrue(info.levels.isEmpty())
        assertEquals(0, index.feedInfo.stopCount - 6) // 默认 mini 包不受层级夹具影响
    }
}
