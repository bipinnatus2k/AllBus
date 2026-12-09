@file:Suppress("LargeClass") // 六 op 语义与错误矩阵集中一组测试;拆分会割裂错误矩阵的对照关系

package io.allbus.core.gtfs.query

import io.allbus.core.gtfs.index.GtfsStaticIndex
import io.allbus.core.gtfs.ingest.GtfsIngestor
import io.allbus.core.gtfs.ingest.SnapshotZip
import io.allbus.core.gtfs.rt.RtAlert
import io.allbus.core.gtfs.rt.RtCarriage
import io.allbus.core.gtfs.rt.RtEntitySelector
import io.allbus.core.gtfs.rt.RtModification
import io.allbus.core.gtfs.rt.RtPosition
import io.allbus.core.gtfs.rt.RtReplacementStop
import io.allbus.core.gtfs.rt.RtSelectedTrips
import io.allbus.core.gtfs.rt.RtStopSelector
import io.allbus.core.gtfs.rt.RtStopTime
import io.allbus.core.gtfs.rt.RtTimeRange
import io.allbus.core.gtfs.rt.RtTrip
import io.allbus.core.gtfs.rt.RtTripModifications
import io.allbus.core.gtfs.rt.RtTripProperties
import io.allbus.core.gtfs.rt.RtTripUpdate
import io.allbus.core.gtfs.rt.RtVehicle
import io.allbus.core.gtfs.rt.RtVehicleDescriptor
import io.allbus.core.model.Capability
import io.allbus.core.model.Congestion
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.FareQuery
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.WheelchairAccessibility
import io.allbus.core.model.distanceMetersTo
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 六 op 语义与错误矩阵(docs/gtfs-native.md §7.2);映射决策唯一所在。 */
@Suppress("TooManyFunctions") // 测试类按夹具排列组织,函数数自然超限
class GtfsQueryEngineSpec {

    private class MutableClock(var nowMs: Long) : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = Instant.ofEpochMilli(nowMs)
    }

    private fun index(): GtfsStaticIndex = GtfsIngestor().ingest(SnapshotZip.mini()).getOrNull()!!

    private fun engine(
        index: GtfsStaticIndex,
        snapshot: GtfsRtSnapshot? = null,
        nowMs: Long = 1_782_950_400_000L, // 2026-07-02T00:00:00Z = 07-02 08:00+08(周四,运行日)
    ): GtfsQueryEngine = GtfsQueryEngine(index, { _ -> snapshot }, MutableClock(nowMs))

    private fun vehicle(
        tripId: String,
        routeId: String = "R1",
        dir: Int = 0,
        status: Int = 2,
        seq: Int = 1,
        occ: Int? = 2,
        label: String? = "1024",
        tsMs: Long = 1_782_950_400_000L,
    ) = RtVehicle(
        trip = RtTrip(tripId = tripId, routeId = routeId, directionId = dir, scheduleRelationshipRaw = 0),
        vehicleId = "veh-$tripId",
        vehicleLabel = label,
        currentStopSeq = seq,
        statusRaw = status,
        occupancyRaw = occ,
        timestampMs = tsMs,
    )

    private fun tuStop(seq: Int, stopId: String, arrivalMs: Long?, rel: Int? = 0) =
        RtStopTime(
            stopSequence = seq,
            stopId = stopId,
            arrivalTimeMs = arrivalMs,
            departureTimeMs = null,
            arrivalDelaySec = null,
            departureDelaySec = null,
            scheduleRelationshipRaw = rel,
        )

    private fun tripUpdate(tripId: String, routeId: String = "R1", dir: Int = 0, stops: List<RtStopTime>) =
        RtTripUpdate(
            trip = RtTrip(tripId = tripId, routeId = routeId, directionId = dir, scheduleRelationshipRaw = 0),
            delaySec = null,
            timestampMs = null,
            stopTimes = stops,
        )

    private val now = 1_782_950_400_000L

    // ── 静态类 op 直读索引(工单 18:引擎三个包装已删,索引行为由 GtfsIngestorSpec 覆盖) ──

    @Test
    fun `nearby_距离升序_限量`() {
        val idx = index()
        val center = GeoPoint(31.21, 121.41) // mini 固定件中 S1 东广场坐标:自身距离 0 唯一居首

        val all = idx.nearby(center, null)
        // mini 固定件 6 站:S0 为 location_type=1 车站也参与就近(层级特性:车站有坐标)
        assertEquals(6, all.size)
        assertEquals("S1", all.first().id.raw)
        assertTrue(all.all { it.position != null })
        val distances = all.map { center.distanceMetersTo(it.position!!) }
        assertEquals(distances.sorted(), distances)

        val limited = idx.nearby(center, 2)
        assertEquals(2, limited.size)
        assertEquals("S1", limited.first().id.raw)
    }

    // ── routeRealtime ──

    @Test
    fun `routeRealtime_无快照_Network30s`() = runTest {
        val err = engine(index(), snapshot = null).routeRealtime(RouteId("R1"), DirectionId("0")).errorOrNull()
        assertTrue(err is TransitError.Network)
        assertEquals(30_000L, (err as TransitError.Network).retryAfterMs)
    }

    @Test
    fun `routeRealtime_stale_Network30s_不放假数据`() = runTest {
        val snap = GtfsRtSnapshot(listOf(vehicle("T1")), emptyList(), emptyList(), fetchedAtMs = now - 600_000, stale = true)
        val err = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0")).errorOrNull()
        assertTrue(err is TransitError.Network && err.retryAfterMs == 30_000L)
    }

    @Test
    fun `routeRealtime_投影到众数pattern_占用映射_label兜底`() = runTest {
        val snap = GtfsRtSnapshot(
            vehicles = listOf(vehicle("T1", seq = 1, status = 2, occ = 2, label = "1024")),
            tripUpdates = emptyList(),
            alerts = emptyList(),
            fetchedAtMs = now,
            stale = false,
        )
        val rt = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!
        assertEquals(1, rt.vehicles.size)
        val v = rt.vehicles[0]
        assertEquals(1, v.atStopSeq) // feed seq 1 → 众数 pattern [S1,S2,S3] 位置 1
        assertEquals(io.allbus.core.model.VehicleStatus.MOVING, v.status) // IN_TRANSIT_TO
        assertEquals(io.allbus.core.model.Occupancy.FEW, v.occupancy) // FEW_SEATS_AVAILABLE
        assertEquals("1024", v.label)
        assertNull(v.eta) // 线路视图无 eta,由宿主推导/渲染 N 站外
    }

    @Test
    fun `routeRealtime_STOPPED_AT与过期车剔除`() = runTest {
        val snap = GtfsRtSnapshot(
            vehicles = listOf(
                vehicle("T1", status = 1, seq = 2), // STOPPED_AT → AT_STOP
                vehicle("T2", seq = 0, tsMs = now - 11 * 60_000), // 超 10 分钟 → 剔除
            ),
            tripUpdates = emptyList(),
            alerts = emptyList(),
            fetchedAtMs = now,
            stale = false,
        )
        val rt = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!
        assertEquals(1, rt.vehicles.size)
        assertEquals(io.allbus.core.model.VehicleStatus.AT_STOP, rt.vehicles[0].status)
        assertEquals(2, rt.vehicles[0].atStopSeq)
    }

    @Test
    fun `routeRealtime_线路或方向不匹配_过滤_空列表Ok`() = runTest {
        val snap = GtfsRtSnapshot(
            vehicles = listOf(vehicle("T5", routeId = "R2", dir = 0, seq = 0), vehicle("T4", dir = 1, seq = 0)),
            tripUpdates = emptyList(),
            alerts = emptyList(),
            fetchedAtMs = now,
            stale = false,
        )
        val rt = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!
        assertEquals(0, rt.vehicles.size) // 此刻暂无 → Ok([]) → Ready([])
    }

    @Test
    fun `routeRealtime_未知trip_跳过`() = runTest {
        val snap = GtfsRtSnapshot(
            vehicles = listOf(vehicle("T999", seq = 0), vehicle("T1", seq = 1)),
            tripUpdates = emptyList(),
            alerts = emptyList(),
            fetchedAtMs = now,
            stale = false,
        )
        val rt = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!
        assertEquals(1, rt.vehicles.size)
    }

    @Test
    fun `routeRealtime_TripDescriptor缺route与direction_回退静态行程`() = runTest {
        // 真实 feed(Ełk/Gdańsk)常只给 trip_id;route/direction/status 均可缺省
        val v = RtVehicle(
            trip = RtTrip(tripId = "T1", routeId = null, directionId = null, scheduleRelationshipRaw = 0),
            vehicleId = "veh-T1",
            vehicleLabel = null,
            currentStopSeq = 1,
            statusRaw = null,
            occupancyRaw = null,
            timestampMs = now,
        )
        val snap = GtfsRtSnapshot(listOf(v), emptyList(), emptyList(), now, stale = false)
        val rt = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!
        assertEquals(1, rt.vehicles.size)
        assertEquals("veh-T1", rt.vehicles[0].vehicleId.raw)
        assertEquals("T1", rt.vehicles[0].label) // label 缺失回退 trip_id
        assertEquals(io.allbus.core.model.VehicleStatus.MOVING, rt.vehicles[0].status) // proto 缺省 IN_TRANSIT_TO
        assertEquals(1, rt.vehicles[0].atStopSeq)
    }

    // ── stopArrivals ──

    @Test
    fun `stopArrivals_新鲜预测_eta与AtStop_去重_线路过滤`() = runTest {
        val snap = GtfsRtSnapshot(
            vehicles = emptyList(),
            tripUpdates = listOf(
                tripUpdate("T1", stops = listOf(tuStop(1, "S2", now + 4 * 60_000))),
                tripUpdate("T2", stops = listOf(tuStop(1, "S2", now - 15_000))), // 预测已过 → 钳 0 → AtStop
                tripUpdate("T2", stops = listOf(tuStop(1, "S2", now + 45_000))), // 同 trip 同站 → 去重取最早
                tripUpdate("T4", dir = 1, stops = listOf(tuStop(1, "S2", now + 9 * 60_000))),
                tripUpdate("T9", routeId = "R2", stops = listOf(tuStop(1, "S2", now + 2 * 60_000))), // routeId 过滤
                tripUpdate("T3", stops = listOf(tuStop(1, "S2", now + 60_000, rel = 1))), // SKIPPED 跳过
            ),
            alerts = emptyList(),
            fetchedAtMs = now,
            stale = false,
        )
        val sa = engine(index(), snap).stopArrivals(StopId("S2"), RouteId("R1"), limit = 10).getOrNull()!!
        assertEquals(2, sa.routes.size) // dir0 + dir1 两组
        val dir0 = sa.routes.first { it.directionId!!.raw == "0" }.arrivals
        val dir1 = sa.routes.first { it.directionId!!.raw == "1" }.arrivals
        assertEquals(2, dir0.size) // T1(4min) + T2(AtStop,去重取最早);T3 SKIPPED 跳过
        assertEquals(1, dir1.size) // T4(9min)
        assertTrue(dir0.any { it.eta is Eta.AtStop })
        assertTrue(dir0.any { it.eta is Eta.In && (it.eta as Eta.In).minutes == 4 })
        assertTrue(dir1.any { it.eta is Eta.In && (it.eta as Eta.In).minutes == 9 })
    }

    @Test
    fun `stopArrivals_仅stop_sequence且TripDescriptor缺route与direction`() = runTest {
        // 真实 feed(Ełk):TripUpdate 只给 trip_id + stop_sequence,无 stop_id/route_id/direction_id
        val tu = RtTripUpdate(
            trip = RtTrip(tripId = "T1", routeId = null, directionId = null, scheduleRelationshipRaw = 0),
            delaySec = null,
            timestampMs = null,
            stopTimes = listOf(
                RtStopTime(
                    stopSequence = 1,
                    stopId = null,
                    arrivalTimeMs = now + 4 * 60_000,
                    departureTimeMs = null,
                    arrivalDelaySec = null,
                    departureDelaySec = null,
                    scheduleRelationshipRaw = 0,
                ),
            ),
        )
        val snap = GtfsRtSnapshot(emptyList(), listOf(tu), emptyList(), now, stale = false)
        val sa = engine(index(), snap).stopArrivals(StopId("S2"), null, limit = 10).getOrNull()!!
        assertEquals(1, sa.routes.size) // 空分组不展示
        assertEquals("R1", sa.routes[0].route.id.raw)
        assertEquals("0", sa.routes[0].directionId!!.raw)
        val eta = sa.routes[0].arrivals.single().eta as Eta.In
        assertEquals(4, eta.minutes)
    }

    @Test
    fun `stopArrivals_静态未知trip_按descriptor路线与stop_id展示绝对时刻`() = runTest {
        // feed 版本漂移(RT trip_id 不在静态包):仍可按 descriptor route/direction + stop_id 展示
        val tu = RtTripUpdate(
            trip = RtTrip(tripId = "GHOST", routeId = "R1", directionId = 0, scheduleRelationshipRaw = 0),
            delaySec = null,
            timestampMs = null,
            stopTimes = listOf(
                RtStopTime(
                    stopSequence = 1,
                    stopId = "S2",
                    arrivalTimeMs = now + 3 * 60_000,
                    departureTimeMs = null,
                    arrivalDelaySec = null,
                    departureDelaySec = null,
                    scheduleRelationshipRaw = 0,
                ),
            ),
        )
        val snap = GtfsRtSnapshot(emptyList(), listOf(tu), emptyList(), now, stale = false)
        val sa = engine(index(), snap).stopArrivals(StopId("S2"), null, limit = 10).getOrNull()!!
        assertEquals(1, sa.routes.size)
        val arrival = sa.routes[0].arrivals.single()
        assertEquals(3, (arrival.eta as Eta.In).minutes)
        assertEquals("GHOST", arrival.vehicleId?.raw) // trip_id 作为占位标识保留
    }

    @Test
    fun `stopArrivals_stale_降级时刻表`() = runTest {
        val snap = GtfsRtSnapshot(emptyList(), emptyList(), emptyList(), fetchedAtMs = now - 600_000, stale = true)
        val sa = engine(index(), snap).stopArrivals(StopId("S2"), null, limit = 10).getOrNull()!!
        val arrivals = sa.routes.flatMap { it.arrivals }
        assertEquals(4, arrivals.size) // T1 08:10 / T2 08:15 / T3 08:40 / T4 09:10(+08)
        assertTrue(arrivals.all { it.eta is Eta.Scheduled })
        // 升序
        val times = arrivals.map { (it.eta as Eta.Scheduled).time.toEpochMilli() }
        assertEquals(times.sorted(), times)
    }

    @Test
    fun `stopArrivals_无快照_时刻表兜底`() = runTest {
        val sa = engine(index(), snapshot = null).stopArrivals(StopId("S2"), null, limit = 10).getOrNull()!!
        assertTrue(sa.routes.flatMap { it.arrivals }.isNotEmpty())
    }

    // ── 频率制班次(frequencies.txt)与 TripDescriptor.start_date/start_time ──

    private fun frequencyIndex(): GtfsStaticIndex = GtfsIngestor().ingest(
        SnapshotZip.mini(
            mapOf(
                "frequencies.txt" to """
                    trip_id,start_time,end_time,headway_secs,exact_times
                    T5,10:00:00,12:00:00,600,0
                """.trimIndent() + "\n",
            ),
        ),
    ).getOrNull()!!

    @Test
    fun `stopArrivals_频率制时刻表班次携带headway_模板班次不再单列`() = runTest {
        // 09:55+08(07-02 01:55Z);T5 模板 09:30 被抑制,展开 10:00 起每 10 分钟
        val sa = engine(frequencyIndex(), snapshot = null, nowMs = 1_782_957_300_000L)
            .stopArrivals(StopId("S1"), RouteId("R2"), limit = 3)
            .getOrNull()!!
        val arrivals = sa.routes.single().arrivals
        assertEquals(3, arrivals.size)
        val times = arrivals.map { (it.eta as Eta.Scheduled).time }
        assertEquals(
            listOf(
                Instant.parse("2026-07-02T02:00:00Z"),
                Instant.parse("2026-07-02T02:10:00Z"),
                Instant.parse("2026-07-02T02:20:00Z"),
            ),
            times,
        )
        assertTrue(arrivals.all { it.frequency?.headwaySeconds == 600 })
    }

    @Test
    fun `stopArrivals_start_time区分同一trip的多个频率实例`() = runTest {
        fun tu(startTime: String, arrivalMs: Long) = RtTripUpdate(
            trip = RtTrip("T1", "R1", 0, 0, startTime = startTime),
            delaySec = null,
            timestampMs = null,
            stopTimes = listOf(tuStop(1, "S2", arrivalMs)),
        )
        val snap = GtfsRtSnapshot(
            vehicles = emptyList(),
            tripUpdates = listOf(
                tu("08:05:00", now + 4 * 60_000),
                tu("09:05:00", now + 7 * 60_000),
            ),
            alerts = emptyList(),
            fetchedAtMs = now,
            stale = false,
        )
        val arrivals = engine(index(), snap).stopArrivals(StopId("S2"), RouteId("R1"), limit = 10)
            .getOrNull()!!.routes.single().arrivals
        assertEquals(2, arrivals.size) // 两个实例各自保留
        assertEquals(listOf(4, 7), arrivals.map { (it.eta as Eta.In).minutes })
    }

    @Test
    fun `stopArrivals_start_date作为服务日计算静态时刻与延误`() = runTest {
        // 07-03 08:00+08 是 calendar_dates 删除日;start_date=07-02 仍可算出静态时刻
        val friday = 1_783_036_800_000L
        val tu = RtTripUpdate(
            trip = RtTrip("T1", "R1", 0, 0, startTime = "08:10:00", startDate = "20260702"),
            delaySec = null,
            timestampMs = null,
            stopTimes = listOf(
                RtStopTime(
                    stopSequence = 1,
                    stopId = "S2",
                    arrivalTimeMs = null,
                    departureTimeMs = null,
                    arrivalDelaySec = 0,
                    departureDelaySec = null,
                    scheduleRelationshipRaw = 0,
                ),
            ),
        )
        val snap = GtfsRtSnapshot(emptyList(), listOf(tu), emptyList(), friday, stale = false)
        val arrival = engine(index(), snap, nowMs = friday)
            .stopArrivals(StopId("S2"), RouteId("R1"), limit = 10)
            .getOrNull()!!.routes.single().arrivals.single()
        assertTrue(arrival.eta is Eta.AtStop) // 静态时刻在 24h 前,钳到 AtStop
        assertEquals(0, arrival.delaySeconds)
    }

    @Test
    fun `stopArrivals_无start_date仍回退今天`() = runTest {
        // 同 delay-only 形态,但 start_date 缺省 → 今天(07-03 不运行)无法计算 → 走时刻表兜底
        val friday = 1_783_036_800_000L
        val tu = RtTripUpdate(
            trip = RtTrip("T1", "R1", 0, 0),
            delaySec = null,
            timestampMs = null,
            stopTimes = listOf(
                RtStopTime(
                    stopSequence = 1,
                    stopId = "S2",
                    arrivalTimeMs = null,
                    departureTimeMs = null,
                    arrivalDelaySec = 0,
                    departureDelaySec = null,
                    scheduleRelationshipRaw = 0,
                ),
            ),
        )
        val snap = GtfsRtSnapshot(emptyList(), listOf(tu), emptyList(), friday, stale = false)
        val outcome = engine(index(), snap, nowMs = friday).stopArrivals(StopId("S2"), RouteId("R1"), limit = 10)
        assertTrue("实际: $outcome", outcome.errorOrNull() is TransitError.Empty)
    }

    @Test
    fun `stopArrivals_未知站_Empty_当日无班次_Empty_在班次但在窗外_Ok空`() = runTest {
        val e = engine(index())
        assertTrue(e.stopArrivals(StopId("NOPE"), null, null).errorOrNull() is TransitError.Empty)
        // 07-03 例外删除:无班次 → Empty(00:00Z = 07-03 08:00+08)
        val fri = MutableClock(1_783_036_800_000L)
        val eFri = GtfsQueryEngine(index(), { _ -> null }, fri)
        assertTrue(eFri.stopArrivals(StopId("S2"), null, null).errorOrNull() is TransitError.Empty)
        // 当日有班次但窗外(09:30+08 起 10 分钟窗内无班次;T6 25:10 属当日) → Ok 空 = 此刻暂无
        val eNarrow = GtfsQueryEngine(index(), { _ -> null }, MutableClock(1_782_953_800_000L), arrivalsHorizon = Duration.ofMinutes(10))
        val narrow = eNarrow.stopArrivals(StopId("S2"), null, null).getOrNull()!!
        assertTrue(narrow.routes.isEmpty())
    }

    @Test
    fun `stopArrivals_limit_每组截断`() = runTest {
        val sa = engine(index()).stopArrivals(StopId("S2"), null, limit = 2).getOrNull()!!
        assertTrue(sa.routes.all { it.arrivals.size <= 2 })
        assertEquals(3, sa.routes.sumOf { it.arrivals.size }) // dir0 3 班次截为 2 + dir1 1
    }

    // ── notices ──

    @Test
    fun `notices_过期过滤_SEVERE置顶_分页`() = runTest {
        val snap = GtfsRtSnapshot(
            vehicles = emptyList(),
            tripUpdates = emptyList(),
            alerts = listOf(
                RtAlert(id = "a1", title = "普通", body = "b1", activeStartMs = now - 300_000, activeEndMs = null, severityRaw = 2),
                RtAlert(id = "a2", title = "严重", body = "b2", activeStartMs = now - 100_000, activeEndMs = null, severityRaw = 4),
                RtAlert(id = "a3", title = "已过期", body = "b3", activeStartMs = now - 900_000, activeEndMs = now - 600_000, severityRaw = 2),
                RtAlert(id = "a4", title = "更旧", body = "b4", activeStartMs = now - 400_000, activeEndMs = null, severityRaw = 2),
            ),
            fetchedAtMs = now,
            stale = false,
        )
        val page0 = engine(index(), snap).notices(0, 2).getOrNull()!!
        assertEquals(2, page0.items.size)
        assertEquals("a2", page0.items[0].id) // SEVERE 置顶
        assertTrue(page0.items[0].pinned)
        assertNotNull(page0.nextCursor)
        val page1 = engine(index(), snap).notices(page0.nextCursor!!, 2).getOrNull()!!
        assertEquals("a4", page1.items[0].id)
        assertNull(page1.nextCursor) // a3 过滤后只剩 3 条
    }

    @Test
    fun `notices_无快照_Ok空页_过期快照仍可用`() = runTest {
        val empty = engine(index(), snapshot = null).notices(0, 20).getOrNull()!!
        assertEquals(0, empty.items.size)
        assertNull(empty.nextCursor)
        val staleSnap = GtfsRtSnapshot(
            emptyList(),
            emptyList(),
            listOf(RtAlert("a1", "旧公告", "b", now - 300_000, null, 2)),
            fetchedAtMs = now - 600_000,
            stale = true,
        )
        assertEquals(1, engine(index(), staleSnap).notices(0, 20).getOrNull()!!.items.size)
    }

    // ── 到站可信度增强:uncertainty / 车辆身份 / 拥挤度 / 站台 / headsign ──

    @Test
    fun `stopArrivals_uncertainty_车辆身份_站台_headsign_延误`() = runTest {
        val st = RtStopTime(
            stopSequence = 1,
            stopId = "S2",
            arrivalTimeMs = now + 4 * 60_000,
            departureTimeMs = null,
            arrivalDelaySec = null,
            departureDelaySec = null,
            scheduleRelationshipRaw = 0,
            arrivalUncertaintySec = 120, // 2 分钟
            assignedStopId = "P2",
            stopHeadsign = "科技园",
        )
        val tu = RtTripUpdate(
            trip = RtTrip("T1", "R1", 0, 0, startTime = "08:04:00", startDate = "20260702"),
            delaySec = null,
            timestampMs = null,
            stopTimes = listOf(st),
            vehicle = RtVehicleDescriptor("V9", "K1", "沪A·12345", 1),
            tripProperties = RtTripProperties(
                tripId = "T1",
                startDate = "20260702",
                startTime = "08:04:00",
                tripHeadsign = "科技园",
                tripShortName = "S1",
            ),
        )
        val snap = GtfsRtSnapshot(emptyList(), listOf(tu), emptyList(), now, stale = false)
        val a = engine(index(), snap).stopArrivals(StopId("S2"), RouteId("R1"), limit = 10)
            .getOrNull()!!.routes.single().arrivals.single()
        assertEquals("V9", a.vehicleId?.raw) // TU.vehicle.id 优先于 tripId
        assertEquals("K1", a.vehicleLabel)
        assertEquals("沪A·12345", a.vehiclePlate)
        assertEquals(WheelchairAccessibility.ACCESSIBLE, a.wheelchairAccessible)
        assertEquals(2, a.uncertaintyMinutes)
        assertEquals("P2", a.platformCode)
        assertEquals("科技园", a.headsign)
        assertEquals("S1", a.tripShortName)
        assertEquals(-360, a.delaySeconds) // 预测 08:04 vs 静态 T1@S2 08:10(+08)
        assertNull(a.frequency)
    }

    @Test
    fun `stopArrivals_地点拥挤度与车厢来自VP_发车满载度兜底`() = runTest {
        val vp = RtVehicle(
            trip = RtTrip("T1", "R1", 0, 0),
            vehicleId = "V9",
            vehicleLabel = "K1",
            currentStopSeq = 1,
            statusRaw = 2,
            occupancyRaw = null,
            timestampMs = now,
            licensePlate = "沪A·12345",
            wheelchairRaw = 2,
            stopId = "S2",
            congestionRaw = 3, // CONGESTION
            occupancyPercent = 65,
            carriages = listOf(RtCarriage("1", 40), RtCarriage("2", 80)),
        )
        val st = RtStopTime(
            stopSequence = 1,
            stopId = "S2",
            arrivalTimeMs = now + 4 * 60_000,
            departureTimeMs = null,
            arrivalDelaySec = 120,
            departureDelaySec = null,
            scheduleRelationshipRaw = 0,
            departureUncertaintySec = 60, // arrival 缺省 → departure 兜底
            departureOccupancyRaw = 4, // FULL
        )
        val tu = RtTripUpdate(
            trip = RtTrip("T1", "R1", 0, 0),
            delaySec = null,
            timestampMs = null,
            stopTimes = listOf(st),
        )
        val snap = GtfsRtSnapshot(listOf(vp), listOf(tu), emptyList(), now, stale = false)
        val a = engine(index(), snap).stopArrivals(StopId("S2"), RouteId("R1"), limit = 10)
            .getOrNull()!!.routes.single().arrivals.single()
        assertEquals("V9", a.vehicleId?.raw) // TU 无 vehicle → VP 身份兜底
        assertEquals("K1", a.vehicleLabel)
        assertEquals("沪A·12345", a.vehiclePlate)
        assertEquals(WheelchairAccessibility.NOT_ACCESSIBLE, a.wheelchairAccessible)
        assertEquals(io.allbus.core.model.Occupancy.FULL, a.occupancy) // departure_occupancy_status
        assertEquals(65, a.occupancyPercent)
        assertEquals(Congestion.HEAVY, a.congestion)
        assertEquals(2, a.carriages.size)
        assertEquals(40, a.carriages[0].occupancyPercent)
        assertEquals(1, a.uncertaintyMinutes)
        assertEquals(120, a.delaySeconds)
    }

    @Test
    fun `routeRealtime_VehiclePosition坐标_路况_拥挤度_车牌_无障碍_车厢`() = runTest {
        val vp = RtVehicle(
            trip = RtTrip("T1", "R1", 0, 0),
            vehicleId = "V9",
            vehicleLabel = "K1",
            currentStopSeq = 1,
            statusRaw = 1,
            occupancyRaw = 2,
            timestampMs = now,
            licensePlate = "沪B·98765",
            wheelchairRaw = 1,
            stopId = "S2",
            position = RtPosition(latitude = 31.22f, longitude = 121.42f, bearing = 45f, odometer = 1200.0, speed = 5.5f),
            congestionRaw = 2, // STOP_AND_GO
            occupancyPercent = 55,
            carriages = listOf(RtCarriage("1", 30), RtCarriage("2", 70)),
        )
        val snap = GtfsRtSnapshot(listOf(vp), emptyList(), emptyList(), now, stale = false)
        val v = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0"))
            .getOrNull()!!.vehicles.single()
        assertEquals(1, v.atStopSeq)
        assertEquals(31.22, v.position!!.lat, 0.0001)
        assertEquals(121.42, v.position!!.lon, 0.0001)
        assertEquals(45f, v.bearing!!, 0.0001f)
        assertEquals(5.5f, v.speedMps!!, 0.0001f)
        assertEquals(StopId("S2"), v.stopId)
        assertEquals(Congestion.MODERATE, v.congestion)
        assertEquals(55, v.occupancyPercent)
        assertEquals("沪B·98765", v.licensePlate)
        assertEquals(WheelchairAccessibility.ACCESSIBLE, v.wheelchairAccessible)
        assertEquals(2, v.carriages.size)
        assertEquals(70, v.carriages[1].occupancyPercent)
        assertEquals(io.allbus.core.model.Occupancy.FEW, v.occupancy)
    }

    @Test
    fun `routeRealtime_仅stop_id无current_stop_sequence_按静态索引投影`() = runTest {
        // 部分 feed 只给 stop_id;不能因此丢车。
        val vp = RtVehicle(
            trip = RtTrip("T1", "R1", 0, 0),
            vehicleId = "V9",
            vehicleLabel = null,
            currentStopSeq = null,
            statusRaw = 1,
            occupancyRaw = null,
            timestampMs = now,
            stopId = "S2",
        )
        val snap = GtfsRtSnapshot(listOf(vp), emptyList(), emptyList(), now, stale = false)
        val v = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0"))
            .getOrNull()!!.vehicles.single()
        assertEquals(1, v.atStopSeq) // S2 在 R1/0 众数 pattern [S1,S2,S3] 的位置 1
        assertEquals(io.allbus.core.model.VehicleStatus.AT_STOP, v.status)
        assertEquals("V9", v.vehicleId.raw)
    }

    @Test
    fun `routeRealtime_缺stop_sequence且stop_id不在pattern_仍跳过`() = runTest {
        val vp = RtVehicle(
            trip = RtTrip("T1", "R1", 0, 0),
            vehicleId = "V9",
            vehicleLabel = null,
            currentStopSeq = null,
            statusRaw = 1,
            occupancyRaw = null,
            timestampMs = now,
            stopId = "S4", // S4 不在 R1/0 众数 pattern
        )
        val snap = GtfsRtSnapshot(listOf(vp), emptyList(), emptyList(), now, stale = false)
        val rt = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!
        assertTrue(rt.vehicles.isEmpty())
    }

    @Test
    fun `stopArrivals_assigned_stop_id解析为静态platform_code`() = runTest {
        // 站点层级夹具:S1 的 platform_code=A;RT 临时站台 id 指向 S1 时应展示站台码
        val idx = io.allbus.core.gtfs.ingest.StationHierarchyFixtures.index()
        val st = RtStopTime(
            stopSequence = 1,
            stopId = "S2",
            arrivalTimeMs = now + 4 * 60_000,
            departureTimeMs = null,
            arrivalDelaySec = null,
            departureDelaySec = null,
            scheduleRelationshipRaw = 0,
            assignedStopId = "S1",
        )
        val tu = RtTripUpdate(
            trip = RtTrip("T1", "R1", 0, 0),
            delaySec = null,
            timestampMs = null,
            stopTimes = listOf(st),
        )
        val snap = GtfsRtSnapshot(emptyList(), listOf(tu), emptyList(), now, stale = false)
        val arrival = engine(idx, snap).stopArrivals(StopId("S2"), RouteId("R1"), limit = 10)
            .getOrNull()!!.routes.single().arrivals.single()
        assertEquals("A", arrival.platformCode)
    }

    @Test
    fun `stopArrivals_未知assigned_stop_id回退原始id`() = runTest {
        val st = RtStopTime(
            stopSequence = 1,
            stopId = "S2",
            arrivalTimeMs = now + 4 * 60_000,
            departureTimeMs = null,
            arrivalDelaySec = null,
            departureDelaySec = null,
            scheduleRelationshipRaw = 0,
            assignedStopId = "P2",
        )
        val tu = RtTripUpdate(
            trip = RtTrip("T1", "R1", 0, 0),
            delaySec = null,
            timestampMs = null,
            stopTimes = listOf(st),
        )
        val snap = GtfsRtSnapshot(emptyList(), listOf(tu), emptyList(), now, stale = false)
        val arrival = engine(index(), snap).stopArrivals(StopId("S2"), RouteId("R1"), limit = 10)
            .getOrNull()!!.routes.single().arrivals.single()
        assertEquals("P2", arrival.platformCode)
    }

    // ── TripModifications → 领域 TripModification ──

    private fun modificationEntity(
        tripIds: List<String>,
        serviceAlertId: String? = null,
        lastModifiedMs: Long? = 1_700_000_500_000L,
    ) = RtTripModifications(
        selectedTrips = listOf(RtSelectedTrips(tripIds = tripIds, shapeId = null)),
        startTimes = emptyList(),
        serviceDates = emptyList(),
        modifications = listOf(
            RtModification(
                startStopSelector = RtStopSelector(stopSequence = 1, stopId = "S1"),
                endStopSelector = RtStopSelector(stopSequence = 3, stopId = "S3"),
                propagatedModificationDelaySec = 120,
                replacementStops = listOf(
                    RtReplacementStop(travelTimeToStopSec = 300, stopId = "S4"),
                    RtReplacementStop(travelTimeToStopSec = null, stopId = "S5"),
                ),
                serviceAlertId = serviceAlertId,
                lastModifiedTimeMs = lastModifiedMs,
            ),
        ),
    )

    @Test
    fun `routeRealtime_TripModification_标题描述_替换站_时间`() = runTest {
        val alert = RtAlert(
            id = "a1",
            title = "<b>1路临时改道</b>",
            body = "因  施工",
            activeStartMs = null,
            activeEndMs = null,
            severityRaw = 3,
        )
        val snap = GtfsRtSnapshot(
            vehicles = emptyList(),
            tripUpdates = emptyList(),
            alerts = listOf(alert),
            fetchedAtMs = now,
            stale = false,
            tripModifications = listOf(modificationEntity(listOf("T1", "T2"), serviceAlertId = "a1")),
        )
        val m = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0"))
            .getOrNull()!!.modifications.single()
        assertEquals(RouteId("R1"), m.routeId)
        assertEquals(DirectionId("0"), m.directionId)
        assertEquals(listOf("T1", "T2"), m.tripIds)
        assertEquals("1路临时改道", m.title) // HTML 清洗
        assertEquals("因 施工", m.description)
        assertEquals(listOf(StopId("S1"), StopId("S3")), m.replacedStopIds)
        assertEquals(2, m.replacementStops.size)
        assertEquals(StopId("S4"), m.replacementStops[0].stop.stopId)
        assertEquals("南门", m.replacementStops[0].stop.name) // 静态站名
        assertEquals(0, m.replacementStops[0].stop.seq)
        assertEquals(300, m.replacementStops[0].travelTimeToStopSeconds)
        assertEquals(StopId("S5"), m.replacementStops[1].stop.stopId)
        assertEquals("S5 上客点", m.replacementStops[1].stop.name)
        assertEquals(1, m.replacementStops[1].stop.seq)
        assertEquals(Instant.ofEpochMilli(1_700_000_500_000L), m.startsAt)
    }

    @Test
    fun `routeRealtime_TripModification按所选行程的线路与方向过滤`() = runTest {
        // T4 属 R1 方向 1;R1/0 不应看到,R1/1 应看到
        val snap = GtfsRtSnapshot(
            vehicles = emptyList(),
            tripUpdates = emptyList(),
            alerts = emptyList(),
            fetchedAtMs = now,
            stale = false,
            tripModifications = listOf(modificationEntity(listOf("T4"))),
        )
        val eng = engine(index(), snap)
        assertTrue(eng.routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!.modifications.isEmpty())
        assertEquals(1, eng.routeRealtime(RouteId("R1"), DirectionId("1")).getOrNull()!!.modifications.size)
        // 静态未知 trip 无法定位线路/方向 → 不展示
        val unknown = GtfsRtSnapshot(
            vehicles = emptyList(),
            tripUpdates = emptyList(),
            alerts = emptyList(),
            fetchedAtMs = now,
            stale = false,
            tripModifications = listOf(modificationEntity(listOf("GHOST"))),
        )
        assertTrue(engine(index(), unknown).routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!.modifications.isEmpty())
    }

    @Test
    fun `stopArrivals_命中本站的改道随结果返回`() = runTest {
        val entity = RtTripModifications(
            selectedTrips = listOf(RtSelectedTrips(listOf("T1"), null)),
            startTimes = emptyList(),
            serviceDates = emptyList(),
            modifications = listOf(
                RtModification(
                    startStopSelector = RtStopSelector(stopId = "S2"),
                    endStopSelector = null,
                    propagatedModificationDelaySec = null,
                    replacementStops = listOf(RtReplacementStop(null, "S4")),
                    serviceAlertId = null,
                    lastModifiedTimeMs = null,
                ),
            ),
        )
        val snap = GtfsRtSnapshot(
            vehicles = emptyList(),
            tripUpdates = emptyList(),
            alerts = emptyList(),
            fetchedAtMs = now,
            stale = false,
            tripModifications = listOf(entity),
        )
        val sa = engine(index(), snap).stopArrivals(StopId("S2"), RouteId("R1"), limit = 10).getOrNull()!!
        val m = sa.modifications.single()
        assertEquals(listOf(StopId("S2")), m.replacedStopIds)
        assertEquals("S4", m.replacementStops.single().stop.stopId.raw)
    }

    /** 审查修复(P4):逐改道按 service_alert_id 关联告警;无 id 的改道不再兜底挂上本实体首条告警。 */
    @Test
    fun `routeRealtime_改道与告警逐条关联_无id不兜底`() = runTest {
        val alert = RtAlert(id = "a1", title = "改道告警", body = "b", activeStartMs = null, activeEndMs = null, severityRaw = 3)
        val snap = GtfsRtSnapshot(
            vehicles = emptyList(),
            tripUpdates = emptyList(),
            alerts = listOf(alert),
            fetchedAtMs = now,
            stale = false,
            tripModifications = listOf(
                modificationEntity(listOf("T1"), serviceAlertId = "a1"),
                modificationEntity(listOf("T2"), serviceAlertId = null),
            ),
        )
        val mods = engine(index(), snap).routeRealtime(RouteId("R1"), DirectionId("0")).getOrNull()!!.modifications
        assertEquals(2, mods.size)
        val withAlert = mods.single { it.tripIds == listOf("T1") }
        assertEquals("改道告警", withAlert.title)
        val withoutAlert = mods.single { it.tripIds == listOf("T2") }
        assertNull(withoutAlert.title) // 旧实现会把 a1 的标题兜底挂到这条
        // 无告警关联时用行程 id 做稳定键
        assertEquals("trip:T2", withoutAlert.id)
    }

    // ── fareQuote ──

    private fun v2FareIndex(): GtfsStaticIndex = GtfsIngestor().ingest(
        SnapshotZip.mini(
            mapOf(
                "fare_products.txt" to """
                    fare_product_id,fare_product_name,rider_category_id,fare_media_id,amount,currency
                    P1,单程票,,,2.00,CNY
                """.trimIndent() + "\n",
                "fare_leg_rules.txt" to """
                    leg_group_id,network_id,from_area_id,to_area_id,from_timeframe_group_id,to_timeframe_group_id,fare_product_id,rule_priority
                    G1,N1,,,TG1,,P1,
                """.trimIndent() + "\n",
                "networks.txt" to "network_id,network_name\nN1,城区\n",
                "route_networks.txt" to "network_id,route_id\nN1,R1\n",
                "timeframes.txt" to "timeframe_group_id,start_time,end_time,service_id\nTG1,06:00:00,10:00:00,WKDY\n",
            ),
        ),
    ).getOrNull()!!

    @Test
    fun `fareQuote_无票价表_Unsupported`() {
        val err = engine(index()).fareQuote(FareQuery(StopId("S1"), StopId("S3"), RouteId("R1"))).errorOrNull()
        assertTrue(err is TransitError.Unsupported)
        assertEquals(Capability.FARE_QUOTE, (err as TransitError.Unsupported).capability)
    }

    @Test
    fun `fareQuote_未知站点或线路_Empty`() {
        val idx = v2FareIndex()
        assertTrue(engine(idx).fareQuote(FareQuery(StopId("NOPE"), StopId("S3"), RouteId("R1"))).errorOrNull() is TransitError.Empty)
        assertTrue(engine(idx).fareQuote(FareQuery(StopId("S1"), StopId("NOPE"), RouteId("R1"))).errorOrNull() is TransitError.Empty)
        assertTrue(engine(idx).fareQuote(FareQuery(StopId("S1"), StopId("S3"), RouteId("NOPE"))).errorOrNull() is TransitError.Empty)
    }

    @Test
    fun `fareQuote_v2规则命中_按时间段返回产品`() {
        val idx = v2FareIndex()
        // 2026-07-01 00:00Z = 08:00 Asia/Shanghai(周三运行,WKDY 06-10)
        val quote = engine(idx).fareQuote(
            FareQuery(StopId("S1"), StopId("S3"), RouteId("R1"), at = Instant.parse("2026-07-01T00:00:00Z")),
        ).getOrNull()!!
        assertEquals(2.0, quote.amount!!, 0.0001)
        assertEquals("CNY", quote.currency)
        assertEquals("P1", quote.products.single().id)
    }

    @Test
    fun `fareQuote_有票价表但无匹配规则_Empty`() {
        val idx = v2FareIndex()
        // 时间段外
        val outside = engine(idx).fareQuote(
            FareQuery(StopId("S1"), StopId("S3"), RouteId("R1"), at = Instant.parse("2026-07-01T12:00:00Z")),
        )
        assertTrue(outside.errorOrNull() is TransitError.Empty)
    }

    @Test
    fun `notices_informed_entity映射作用域_分类与富内容`() = runTest {
        val alert = RtAlert(
            id = "a1",
            title = "<b>1路绕行</b>",
            body = "因  施工",
            activeStartMs = now - 300_000,
            activeEndMs = null,
            severityRaw = 3,
            activePeriods = listOf(RtTimeRange(now - 300_000, now + 3_600_000)),
            informedEntities = listOf(
                RtEntitySelector(
                    agencyId = "AG",
                    routeId = "R1",
                    routeTypeRaw = 3,
                    trip = RtTrip("T1", null, 0, null),
                    stopId = "S2",
                    directionIdRaw = 0,
                ),
                RtEntitySelector(stopId = "S3"),
            ),
            causeRaw = 6,
            effectRaw = 4,
            url = "https://example.org/alert",
            ttsHeader = "语音标题",
            ttsDescription = "语音正文",
            imageUrl = "https://example.org/a.png",
            imageAlt = "示意图",
        )
        val snap = GtfsRtSnapshot(emptyList(), emptyList(), listOf(alert), fetchedAtMs = now, stale = false)
        val notice = engine(index(), snap).notices(0, 20).getOrNull()!!.items.single()

        assertEquals("a1", notice.id)
        assertEquals("1路绕行", notice.title)
        assertEquals("因 施工", notice.body)
        assertEquals(NoticeSeverity.WARNING, notice.severity)
        assertEquals(NoticeCause.ACCIDENT, notice.cause)
        assertEquals(NoticeEffect.DETOUR, notice.effect)
        assertEquals("https://example.org/alert", notice.url)
        assertEquals("https://example.org/a.png", notice.imageUrl)
        assertEquals("示意图", notice.imageAlt)
        assertEquals("语音标题", notice.ttsTitle)
        assertEquals("语音正文", notice.ttsBody)
        assertEquals(
            listOf(
                NoticeScope(
                    agencyIds = setOf("AG"),
                    routeIds = setOf(RouteId("R1")),
                    routeTypes = setOf(3),
                    directionIds = setOf(DirectionId("0")),
                    tripIds = setOf("T1"),
                    stopIds = setOf(StopId("S2")),
                ),
                // 每个 informed_entity 独立成 scope(元素之间 OR):[S3] 是第二个实体
                NoticeScope(stopIds = setOf(StopId("S3"))),
            ),
            notice.scopes,
        )
        assertEquals(1, notice.activePeriods.size)
        assertEquals(now + 3_600_000, notice.activePeriods.single().end?.toEpochMilli())
    }

    @Test
    fun `notices_多active_period_任一时段有效即保留`() = runTest {
        val snap = GtfsRtSnapshot(
            emptyList(),
            emptyList(),
            listOf(
                // 首段已过期,第二段覆盖现在 → 保留
                RtAlert(
                    id = "a1",
                    title = "跨时段",
                    body = "b",
                    activeStartMs = now - 900_000,
                    activeEndMs = null,
                    severityRaw = 2,
                    activePeriods = listOf(
                        RtTimeRange(now - 900_000, now - 600_000),
                        RtTimeRange(now - 300_000, now + 600_000),
                    ),
                ),
                // 全部已过期 → 过滤
                RtAlert(
                    id = "a2",
                    title = "全过期",
                    body = "b",
                    activeStartMs = now - 900_000,
                    activeEndMs = null,
                    severityRaw = 2,
                    activePeriods = listOf(
                        RtTimeRange(now - 900_000, now - 600_000),
                        RtTimeRange(now - 1_200_000, now - 1_000_000),
                    ),
                ),
                // 尚未开始 → 过滤
                RtAlert(
                    id = "a3",
                    title = "未开始",
                    body = "b",
                    activeStartMs = now + 600_000,
                    activeEndMs = null,
                    severityRaw = 2,
                    activePeriods = listOf(RtTimeRange(now + 600_000, now + 900_000)),
                ),
            ),
            fetchedAtMs = now,
            stale = false,
        )
        val page = engine(index(), snap).notices(0, 20).getOrNull()!!
        assertEquals(listOf("a1"), page.items.map { it.id })
        assertEquals(2, page.items.single().activePeriods.size)
    }

    @Test
    fun `notices_无active_period保留_旧字段单一时段仍过滤`() = runTest {
        val snap = GtfsRtSnapshot(
            emptyList(),
            emptyList(),
            listOf(
                RtAlert("a1", "无时段", "b", now - 300_000, null, 2),
                RtAlert("a2", "旧字段未来", "b", now + 600_000, now + 900_000, 2),
                RtAlert("a3", "旧字段过期", "b", now - 900_000, now - 600_000, 2),
            ),
            fetchedAtMs = now,
            stale = false,
        )
        val page = engine(index(), snap).notices(0, 20).getOrNull()!!
        assertEquals(listOf("a1"), page.items.map { it.id })
    }

    @Test
    fun `notices_排序_SEVERE优先_发布时间倒序_id升序`() = runTest {
        val snap = GtfsRtSnapshot(
            emptyList(),
            emptyList(),
            listOf(
                RtAlert("a1", "普通较新", "b", now - 100_000, null, 2),
                RtAlert("b1", "严重同刻A", "b", now - 500_000, null, 4),
                RtAlert("b2", "严重同刻B", "b", now - 500_000, null, 4),
                RtAlert("a2", "普通较旧", "b", now - 800_000, null, 2),
            ),
            fetchedAtMs = now,
            stale = false,
        )
        val page = engine(index(), snap).notices(0, 20).getOrNull()!!
        assertEquals(listOf("b1", "b2", "a1", "a2"), page.items.map { it.id })
    }
}
