package io.allbus.core.gtfs.index

import io.allbus.core.gtfs.fare.AreaRow
import io.allbus.core.gtfs.fare.FareAttribute
import io.allbus.core.gtfs.fare.FareLegJoinRuleRow
import io.allbus.core.gtfs.fare.FareLegRuleRow
import io.allbus.core.gtfs.fare.FareMediaRow
import io.allbus.core.gtfs.fare.FareProductRow
import io.allbus.core.gtfs.fare.FareRule
import io.allbus.core.gtfs.fare.FareTables
import io.allbus.core.gtfs.fare.FareTransferRuleRow
import io.allbus.core.gtfs.fare.NetworkRow
import io.allbus.core.gtfs.fare.RiderCategoryRow
import io.allbus.core.gtfs.fare.RouteNetworkRow
import io.allbus.core.gtfs.fare.StopAreaRow
import io.allbus.core.gtfs.fare.TimeframeRow
import io.allbus.core.gtfs.time.ServiceCalendar
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FarePaymentMethod
import io.allbus.core.model.FrequencyInfo
import java.io.DataInput
import java.io.DataOutput

/**
 * 快照编解码(docs/gtfs-native.md §17 L4):磁盘格式 = 内存映像的扁平分节
 * (字典 arena / feedInfo / routes+directions / stops / trips / 日历 bitset / 六个扁平数组),
 * 加载 = 读入数组 + 重建少量视图,不做对象图逐字段反射反序列化 → 冷启动 <1s。
 * 损坏/版本不符抛 IllegalArgumentException(StaticStore 捕获 → 从缓存 zip 重摄入)。
 */
@Suppress("TooManyFunctions", "LargeClass") // 快照格式按节对称读写,拆分会割裂格式合同
internal object SnapshotCodec {

    private const val MAGIC = 0x4147534E // "AGSN"
    private const val VERSION = 5 // v5:RouteRec 携带 route_type/agency(公告作用域命中)+ 可空字符串编码统一为 bool+UTF(旧快照拒收 → 从 zip 重摄入)
    private const val HEADER_PAYLOAD_OFFSET = 8L // magic + version
    private const val WRITE_BUFFER_BYTES = 64 * 1024
    private const val MAX_SNAPSHOT_BYTES = 256 * 1024 * 1024

    fun write(index: GtfsStaticIndex, out: DataOutput) {
        // 外壳:magic + version + payload 长度 + CRC32(校验和,docs §7)
        val sink = java.io.ByteArrayOutputStream()
        val data = java.io.DataOutputStream(sink)
        writeBody(index, data)
        data.flush()
        val bytes = sink.toByteArray()
        val crc = java.util.zip.CRC32().apply { update(bytes) }
        out.writeInt(MAGIC)
        out.writeInt(VERSION)
        out.writeInt(bytes.size)
        out.writeInt(crc.value.toInt())
        out.write(bytes)
    }

    /**
     * 流式写快照(生产路径):先占位 16 字节外壳,正文直接写盘并同步累计长度/CRC,
     * 最后回填头部 —— 不再把整份索引(可达数十 MB)复制进 ByteArrayOutputStream。
     */
    fun write(index: GtfsStaticIndex, file: java.io.File) {
        java.io.RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(0)
            raf.writeInt(MAGIC)
            raf.writeInt(VERSION)
            raf.writeInt(0) // payload 长度占位
            raf.writeInt(0) // CRC 占位
            val counting = CountingOutputStream(RandomAccessOutputStream(raf))
            val checked = java.util.zip.CheckedOutputStream(counting, java.util.zip.CRC32())
            val data = java.io.DataOutputStream(java.io.BufferedOutputStream(checked, WRITE_BUFFER_BYTES))
            writeBody(index, data)
            data.flush()
            raf.seek(HEADER_PAYLOAD_OFFSET)
            raf.writeInt(counting.count.toInt())
            raf.writeInt(checked.checksum.value.toInt())
        }
    }

    private fun writeBody(index: GtfsStaticIndex, out: DataOutput) {
        // 字典(arena 单份 UTF-8)
        val dict = index.dict
        out.writeInt(dict.size())
        for (i in 0 until dict.size()) out.writeUTF(dict[i])

        // feedInfo
        out.writeBoolean(index.feedInfo.agencyName != null)
        index.feedInfo.agencyName?.let { out.writeUTF(it) }
        out.writeUTF(index.feedInfo.timezone.id)
        out.writeBoolean(index.feedInfo.feedVersion != null)
        index.feedInfo.feedVersion?.let { out.writeUTF(it) }
        out.writeInt(index.feedInfo.routeCount)
        out.writeInt(index.feedInfo.stopCount)
        out.writeInt(index.feedInfo.tripCount)

        // routes + directions(含众数 pattern stopIdx 序列 + v1 票价摘要 + route_type/agency)
        out.writeInt(index.routes.size)
        for (r in index.routes) {
            out.writeInt(r.idRef)
            out.writeUTF(r.name)
            out.writeBoolean(r.longName != null)
            r.longName?.let { out.writeUTF(it) }
            out.writeUTF(r.searchKey)
            writeOptInt(out, r.routeTypeCode)
            writeNullableString(out, r.agencyId)
            writeNullableString(out, r.agencyName)
            writeFareInfo(out, r.fareInfo)
            out.writeInt(r.directions.size)
            for (d in r.directions) {
                out.writeUTF(d.label)
                out.writeUTF(d.name)
                out.writeInt(d.firstSec)
                out.writeInt(d.lastSec)
                writeFareInfo(out, d.fareInfo)
                writeFrequencyInfo(out, d.frequency)
                out.writeInt(d.modalStops.size)
                for (s in d.modalStops) out.writeInt(s)
            }
        }

        // stops
        writeStops(index, out)

        // pathways(端点同时持久化原始 id 与解析后的 stopIdx;未知站点 = -1)
        out.writeInt(index.pathways.size)
        for (p in index.pathways) {
            out.writeUTF(p.id)
            out.writeInt(p.fromIdRef)
            out.writeInt(p.toIdRef)
            out.writeInt(p.fromStopIdx)
            out.writeInt(p.toStopIdx)
            out.writeInt(p.mode)
            out.writeBoolean(p.isBidirectional)
            writeOptDouble(out, p.lengthMeters)
            writeOptInt(out, p.traversalTimeSeconds)
            writeOptInt(out, p.stairCount)
            writeOptDouble(out, p.maxSlope)
            writeOptDouble(out, p.minWidth)
            writeNullableString(out, p.signpostedAs)
            writeNullableString(out, p.reversedSignpostedAs)
        }

        // levels
        out.writeInt(index.levels.size)
        for (l in index.levels) {
            out.writeUTF(l.id)
            writeOptDouble(out, l.index)
            writeNullableString(out, l.name)
        }

        // trips
        out.writeInt(index.trips.size)
        for (t in index.trips) {
            out.writeInt(t.idRef)
            out.writeInt(t.routeIdx)
            out.writeInt(t.directionIdx)
            out.writeInt(t.serviceIdx)
        }

        // frequencies(频率行按 tripIdx/startSec 排序;空表仍写 0)
        out.writeInt(index.frequencies.size)
        for (f in index.frequencies) {
            out.writeInt(f.tripIdx)
            out.writeInt(f.startSec)
            out.writeInt(f.endSec)
            out.writeInt(f.headwaySec)
        }

        // 日历 bitset 原样(内存映像)
        val cal = index.calendar
        out.writeLong(cal.windowStartEpochDay())
        val orderedIds = cal.orderedServiceIds()
        out.writeInt(orderedIds.size)
        for (id in orderedIds) {
            out.writeUTF(id)
            val bits = cal.bitsFor(id) ?: LongArray(0)
            out.writeInt(bits.size)
            for (w in bits) out.writeLong(w)
        }

        // 六个扁平数组
        writeIntArray(out, index.tripStart)
        writeIntArray(out, index.rowStop)
        writeIntArray(out, index.rowSeq)
        writeIntArray(out, index.rowArr)
        writeIntArray(out, index.rowDep)
        writeIntArray(out, index.invOffsets)
        writeIntArray(out, index.invTrip)
        writeIntArray(out, index.invPos)
        writeFareTables(out, index.fareTables)
    }

    /** stops 段(v2:层级/站台/无障碍字段;可空字符串空串 = null)。 */
    private fun writeStops(index: GtfsStaticIndex, out: DataOutput) {
        out.writeInt(index.stops.size)
        for (s in index.stops) {
            out.writeInt(s.idRef)
            out.writeUTF(s.name)
            out.writeUTF(s.searchKey)
            out.writeBoolean(s.position != null)
            s.position?.let {
                out.writeDouble(it.lat)
                out.writeDouble(it.lon)
            }
            out.writeInt(s.locationType)
            out.writeInt(s.parentRef)
            out.writeInt(s.parentRawRef)
            out.writeInt(s.wheelchair)
            writeNullableString(out, s.platformCode)
            writeNullableString(out, s.stopCode)
            writeNullableString(out, s.description)
            writeNullableString(out, s.url)
            writeNullableString(out, s.ttsName)
            writeNullableString(out, s.zoneId)
            writeNullableString(out, s.timezone)
            writeNullableString(out, s.levelId)
            writeNullableString(out, s.stopAccess)
        }
    }

    @Suppress("LongMethod") // 二进制快照逐字段读取,顺序即格式
    fun read(input: DataInput): GtfsStaticIndex {
        if (input.readInt() != MAGIC) throw IllegalArgumentException("快照格式不符(非 AllBus GTFS 快照)")
        val version = input.readInt()
        if (version != VERSION) throw IllegalArgumentException("快照版本 $version 不受支持(宿主: $VERSION),将从静态包重摄入")
        // 外壳:长度 + CRC32 校验(损坏 → 从静态包重摄入)
        val size = input.readInt()
        if (size < 0 || size > MAX_SNAPSHOT_BYTES) {
            throw IllegalArgumentException("快照长度非法($size),将从静态包重摄入")
        }
        val expectedCrc = input.readInt().toLong() and 0xFFFFFFFFL
        val bytes = ByteArray(size)
        input.readFully(bytes)
        val actualCrc = java.util.zip.CRC32().apply { update(bytes) }.value
        if (actualCrc != expectedCrc) throw IllegalArgumentException("快照校验和不符(损坏),将从静态包重摄入")
        val inner = java.io.DataInputStream(java.io.ByteArrayInputStream(bytes))

        val dict = StringDictionary()
        val dictSize = inner.readInt()
        repeat(dictSize) { dict.intern(inner.readUTF()) }

        val agencyName = if (inner.readBoolean()) inner.readUTF() else null
        val timezone = java.time.ZoneId.of(inner.readUTF())
        val feedVersion = if (inner.readBoolean()) inner.readUTF() else null
        val feedInfo = GtfsFeedInfo(
            agencyName = agencyName,
            timezone = timezone,
            feedVersion = feedVersion,
            routeCount = inner.readInt(),
            stopCount = inner.readInt(),
            tripCount = inner.readInt(),
        )

        val routes = Array(inner.readInt()) {
            val idRef = inner.readInt()
            val name = inner.readUTF()
            val longName = if (inner.readBoolean()) inner.readUTF() else null
            val searchKey = inner.readUTF()
            val routeTypeCode = readOptInt(inner)
            val agencyId = readNullableString(inner)
            val agencyName = readNullableString(inner)
            val fareInfo = readFareInfo(inner)
            val rec = RouteRec(
                idRef = idRef,
                name = name,
                longName = longName,
                searchKey = searchKey,
                routeTypeCode = routeTypeCode,
                agencyId = agencyId,
                agencyName = agencyName,
                fareInfo = fareInfo,
            )
            repeat(inner.readInt()) {
                val label = inner.readUTF()
                val dirName = inner.readUTF()
                val firstSec = inner.readInt()
                val lastSec = inner.readInt()
                val fareInfo = readFareInfo(inner)
                val frequency = readFrequencyInfo(inner)
                val stops = IntArray(inner.readInt()) { inner.readInt() }
                rec.directions.add(DirectionRec(label, dirName, stops, firstSec, lastSec, fareInfo, frequency))
            }
            rec
        }

        val stops = Array(inner.readInt()) {
            val idRef = inner.readInt()
            val name = inner.readUTF()
            val searchKey = inner.readUTF()
            val hasPos = inner.readBoolean()
            val pos = if (hasPos) {
                val lat = inner.readDouble()
                val lon = inner.readDouble()
                io.allbus.core.model.GeoPoint(lat, lon)
            } else {
                null
            }
            StopRec(
                idRef = idRef,
                name = name,
                searchKey = searchKey,
                position = pos,
                locationType = inner.readInt(),
                parentRef = inner.readInt(),
                parentRawRef = inner.readInt(),
                wheelchair = inner.readInt(),
                platformCode = readNullableString(inner),
                stopCode = readNullableString(inner),
                description = readNullableString(inner),
                url = readNullableString(inner),
                ttsName = readNullableString(inner),
                zoneId = readNullableString(inner),
                timezone = readNullableString(inner),
                levelId = readNullableString(inner),
                stopAccess = readNullableString(inner),
            )
        }

        val pathways = Array(inner.readInt()) {
            PathwayRec(
                id = inner.readUTF(),
                fromIdRef = inner.readInt(),
                toIdRef = inner.readInt(),
                fromStopIdx = inner.readInt(),
                toStopIdx = inner.readInt(),
                mode = inner.readInt(),
                isBidirectional = inner.readBoolean(),
                lengthMeters = readOptDouble(inner),
                traversalTimeSeconds = readOptInt(inner),
                stairCount = readOptInt(inner),
                maxSlope = readOptDouble(inner),
                minWidth = readOptDouble(inner),
                signpostedAs = readNullableString(inner),
                reversedSignpostedAs = readNullableString(inner),
            )
        }

        val levels = Array(inner.readInt()) {
            LevelRec(
                id = inner.readUTF(),
                index = readOptDouble(inner),
                name = readNullableString(inner),
            )
        }

        val trips = Array(inner.readInt()) {
            val idRef = inner.readInt()
            val routeIdx = inner.readInt()
            val dirIdx = inner.readInt()
            val svcIdx = inner.readInt()
            TripRec(idRef, routeIdx, dirIdx, svcIdx)
        }

        val frequencies = Array(inner.readInt()) {
            FrequencyRec(
                tripIdx = inner.readInt(),
                startSec = inner.readInt(),
                endSec = inner.readInt(),
                headwaySec = inner.readInt(),
            )
        }

        // 日历 bitset 原样恢复
        val windowStart = java.time.LocalDate.ofEpochDay(inner.readLong())
        val idCount = inner.readInt()
        val orderedIds = ArrayList<String>(idCount)
        val bitsByService = HashMap<String, LongArray>()
        repeat(idCount) {
            val id = inner.readUTF()
            orderedIds.add(id)
            val words = inner.readInt()
            bitsByService[id] = LongArray(words) { inner.readLong() }
        }
        val calendar = ServiceCalendar.fromSnapshot(windowStart, orderedIds, bitsByService)

        val tripStart = readIntArray(inner)
        val rowStop = readIntArray(inner)
        val rowSeq = readIntArray(inner)
        val rowArr = readIntArray(inner)
        val rowDep = readIntArray(inner)
        val invOffsets = readIntArray(inner)
        val invTrip = readIntArray(inner)
        val invPos = readIntArray(inner)
        val fareTables = readFareTables(inner)

        // 重建视图映射
        val detailByRawId = HashMap<String, io.allbus.core.model.RouteDetail>(routes.size)
        val routeIdxByRawId = HashMap<String, Int>(routes.size)
        val stopIdxByRawId = HashMap<String, Int>(stops.size)
        val tripIdxByRawId = HashMap<String, Int>(trips.size)
        routes.forEachIndexed { idx, r ->
            val rawId = dict[r.idRef]
            detailByRawId[rawId] = buildRouteDetail(dict, r, stops)
            routeIdxByRawId[rawId] = idx
        }
        stops.forEachIndexed { idx, s -> stopIdxByRawId[dict[s.idRef]] = idx }
        trips.forEachIndexed { idx, t -> tripIdxByRawId[dict[t.idRef]] = idx }

        return GtfsStaticIndex(
            feedInfo = feedInfo,
            dict = dict,
            routes = routes,
            stops = stops,
            pathways = pathways,
            levels = levels,
            trips = trips,
            routeDetailByRawId = detailByRawId,
            routeIdxByRawId = routeIdxByRawId,
            stopIdxByRawId = stopIdxByRawId,
            tripIdxByRawId = tripIdxByRawId,
            calendar = calendar,
            tripStart = tripStart,
            rowStop = rowStop,
            rowSeq = rowSeq,
            rowArr = rowArr,
            rowDep = rowDep,
            invOffsets = invOffsets,
            invTrip = invTrip,
            invPos = invPos,
            fareTables = fareTables,
            frequencies = frequencies,
        )
    }

    // ── 序列化辅助 ──

    /** 可空字符串:bool + UTF(v5 统一编码;空串与 null 语义分明,不依赖摄入期归一)。 */
    private fun writeNullableString(out: DataOutput, value: String?) {
        out.writeBoolean(value != null)
        value?.let { out.writeUTF(it) }
    }

    private fun readNullableString(src: DataInput): String? = if (src.readBoolean()) src.readUTF() else null

    private fun writeOptDouble(out: DataOutput, value: Double?) {
        out.writeBoolean(value != null)
        if (value != null) out.writeDouble(value)
    }

    private fun readOptDouble(src: DataInput): Double? = if (src.readBoolean()) src.readDouble() else null

    private fun writeOptInt(out: DataOutput, value: Int?) {
        out.writeBoolean(value != null)
        if (value != null) out.writeInt(value)
    }

    private fun readOptInt(src: DataInput): Int? = if (src.readBoolean()) src.readInt() else null

    private fun writeNullableInt(out: DataOutput, value: Int?) {
        out.writeBoolean(value != null)
        value?.let { out.writeInt(it) }
    }

    private fun readNullableInt(src: DataInput): Int? = if (src.readBoolean()) src.readInt() else null

    private fun writeFrequencyInfo(out: DataOutput, info: FrequencyInfo?) {
        out.writeBoolean(info != null)
        if (info == null) return
        writeNullableInt(out, info.headwaySeconds)
        writeNullableInt(out, info.headwayMinSeconds)
        writeNullableInt(out, info.headwayMaxSeconds)
        out.writeBoolean(info.isFrequencyBased)
    }

    private fun readFrequencyInfo(src: DataInput): FrequencyInfo? {
        if (!src.readBoolean()) return null
        return FrequencyInfo(
            headwaySeconds = readNullableInt(src),
            headwayMinSeconds = readNullableInt(src),
            headwayMaxSeconds = readNullableInt(src),
            isFrequencyBased = src.readBoolean(),
        )
    }

    private fun writeFareInfo(out: DataOutput, info: FareInfo?) {
        out.writeBoolean(info != null)
        if (info == null) return
        writeNullableString(out, info.productName)
        out.writeBoolean(info.amount != null)
        info.amount?.let { out.writeDouble(it) }
        writeNullableString(out, info.amountText)
        writeNullableString(out, info.currency)
        writeNullableString(out, info.description)
        out.writeBoolean(info.paymentMethod != null)
        info.paymentMethod?.let { out.writeUTF(it.name) }
        writeNullableInt(out, info.transfers)
        writeNullableInt(out, info.transferDurationMinutes)
        writeNullableString(out, info.riderCategory)
        writeNullableString(out, info.media)
    }

    private fun readFareInfo(src: DataInput): FareInfo? {
        if (!src.readBoolean()) return null
        val productName = readNullableString(src)
        val amount = if (src.readBoolean()) src.readDouble() else null
        val amountText = readNullableString(src)
        val currency = readNullableString(src)
        val description = readNullableString(src)
        val paymentMethod = if (src.readBoolean()) {
            when (val name = src.readUTF()) {
                FarePaymentMethod.ON_BOARD.name -> FarePaymentMethod.ON_BOARD
                FarePaymentMethod.BEFORE_BOARDING.name -> FarePaymentMethod.BEFORE_BOARDING
                FarePaymentMethod.UNKNOWN.name -> FarePaymentMethod.UNKNOWN
                else -> null
            }
        } else {
            null
        }
        return FareInfo(
            productName = productName,
            amount = amount,
            amountText = amountText,
            currency = currency,
            description = description,
            paymentMethod = paymentMethod,
            transfers = readNullableInt(src),
            transferDurationMinutes = readNullableInt(src),
            riderCategory = readNullableString(src),
            media = readNullableString(src),
        )
    }

    @Suppress("LongMethod") // 与 readFareTables 逐字段镜像
    private fun writeFareTables(out: DataOutput, tables: FareTables?) {
        out.writeBoolean(tables != null)
        if (tables == null) return
        // v1
        out.writeInt(tables.v1Attributes.size)
        for (a in tables.v1Attributes) {
            out.writeUTF(a.fareId)
            writeNullableString(out, a.priceText)
            out.writeBoolean(a.price != null)
            a.price?.let { out.writeDouble(it) }
            writeNullableString(out, a.currency)
            writeNullableInt(out, a.paymentMethod)
            writeNullableInt(out, a.transfers)
            writeNullableString(out, a.agencyId)
            writeNullableInt(out, a.transferDurationSeconds)
        }
        out.writeInt(tables.v1Rules.size)
        for (r in tables.v1Rules) {
            out.writeUTF(r.fareId)
            writeNullableString(out, r.routeId)
            writeNullableString(out, r.originId)
            writeNullableString(out, r.destinationId)
            writeNullableString(out, r.containsId)
        }
        // v2
        out.writeInt(tables.media.size)
        for (m in tables.media) {
            out.writeUTF(m.id)
            writeNullableString(out, m.name)
            writeNullableInt(out, m.type)
        }
        out.writeInt(tables.products.size)
        for (p in tables.products) {
            out.writeUTF(p.id)
            writeNullableString(out, p.name)
            writeNullableString(out, p.riderCategoryId)
            writeNullableString(out, p.mediaId)
            writeNullableString(out, p.amountText)
            out.writeBoolean(p.amount != null)
            p.amount?.let { out.writeDouble(it) }
            writeNullableString(out, p.currency)
        }
        out.writeInt(tables.legRules.size)
        for (r in tables.legRules) {
            writeNullableString(out, r.legGroupId)
            writeNullableString(out, r.networkId)
            writeNullableString(out, r.fromAreaId)
            writeNullableString(out, r.toAreaId)
            writeNullableString(out, r.fromTimeframeGroupId)
            writeNullableString(out, r.toTimeframeGroupId)
            out.writeUTF(r.fareProductId)
            writeNullableInt(out, r.rulePriority)
        }
        out.writeInt(tables.transferRules.size)
        for (r in tables.transferRules) {
            writeNullableString(out, r.fromLegGroupId)
            writeNullableString(out, r.toLegGroupId)
            writeNullableInt(out, r.transferCount)
            writeNullableInt(out, r.durationLimitSeconds)
            writeNullableInt(out, r.durationLimitType)
            writeNullableInt(out, r.fareTransferType)
            writeNullableString(out, r.fareProductId)
        }
        out.writeInt(tables.legJoinRules.size)
        for (r in tables.legJoinRules) {
            writeNullableString(out, r.fromNetworkId)
            writeNullableString(out, r.toNetworkId)
            writeNullableString(out, r.fromStopId)
            writeNullableString(out, r.toStopId)
        }
        out.writeInt(tables.areas.size)
        for (a in tables.areas) {
            out.writeUTF(a.id)
            writeNullableString(out, a.name)
        }
        out.writeInt(tables.stopAreas.size)
        for (s in tables.stopAreas) {
            out.writeUTF(s.areaId)
            out.writeUTF(s.stopId)
        }
        out.writeInt(tables.networks.size)
        for (n in tables.networks) {
            out.writeUTF(n.id)
            writeNullableString(out, n.name)
        }
        out.writeInt(tables.routeNetworks.size)
        for (r in tables.routeNetworks) {
            out.writeUTF(r.networkId)
            out.writeUTF(r.routeId)
        }
        out.writeInt(tables.riderCategories.size)
        for (r in tables.riderCategories) {
            out.writeUTF(r.id)
            writeNullableString(out, r.name)
            out.writeBoolean(r.isDefault != null)
            r.isDefault?.let { out.writeBoolean(it) }
            writeNullableString(out, r.eligibilityUrl)
        }
        out.writeInt(tables.timeframes.size)
        for (t in tables.timeframes) {
            out.writeUTF(t.groupId)
            writeNullableInt(out, t.startSeconds)
            writeNullableInt(out, t.endSeconds)
            writeNullableString(out, t.serviceId)
        }
        out.writeInt(tables.presentFiles.size)
        for (name in tables.presentFiles) out.writeUTF(name)
    }

    @Suppress("LongMethod") // 与 writeFareTables 逐字段镜像
    private fun readFareTables(src: DataInput): FareTables? {
        if (!src.readBoolean()) return null
        val v1Attributes = List(src.readInt()) {
            FareAttribute(
                fareId = src.readUTF(),
                priceText = readNullableString(src),
                price = if (src.readBoolean()) src.readDouble() else null,
                currency = readNullableString(src),
                paymentMethod = readNullableInt(src),
                transfers = readNullableInt(src),
                agencyId = readNullableString(src),
                transferDurationSeconds = readNullableInt(src),
            )
        }
        val v1Rules = List(src.readInt()) {
            FareRule(
                fareId = src.readUTF(),
                routeId = readNullableString(src),
                originId = readNullableString(src),
                destinationId = readNullableString(src),
                containsId = readNullableString(src),
            )
        }
        val media = List(src.readInt()) {
            FareMediaRow(src.readUTF(), readNullableString(src), readNullableInt(src))
        }
        val products = List(src.readInt()) {
            FareProductRow(
                id = src.readUTF(),
                name = readNullableString(src),
                riderCategoryId = readNullableString(src),
                mediaId = readNullableString(src),
                amountText = readNullableString(src),
                amount = if (src.readBoolean()) src.readDouble() else null,
                currency = readNullableString(src),
            )
        }
        val legRules = List(src.readInt()) {
            FareLegRuleRow(
                legGroupId = readNullableString(src),
                networkId = readNullableString(src),
                fromAreaId = readNullableString(src),
                toAreaId = readNullableString(src),
                fromTimeframeGroupId = readNullableString(src),
                toTimeframeGroupId = readNullableString(src),
                fareProductId = src.readUTF(),
                rulePriority = readNullableInt(src),
            )
        }
        val transferRules = List(src.readInt()) {
            FareTransferRuleRow(
                fromLegGroupId = readNullableString(src),
                toLegGroupId = readNullableString(src),
                transferCount = readNullableInt(src),
                durationLimitSeconds = readNullableInt(src),
                durationLimitType = readNullableInt(src),
                fareTransferType = readNullableInt(src),
                fareProductId = readNullableString(src),
            )
        }
        val legJoinRules = List(src.readInt()) {
            FareLegJoinRuleRow(
                fromNetworkId = readNullableString(src),
                toNetworkId = readNullableString(src),
                fromStopId = readNullableString(src),
                toStopId = readNullableString(src),
            )
        }
        val areas = List(src.readInt()) { AreaRow(src.readUTF(), readNullableString(src)) }
        val stopAreas = List(src.readInt()) { StopAreaRow(src.readUTF(), src.readUTF()) }
        val networks = List(src.readInt()) { NetworkRow(src.readUTF(), readNullableString(src)) }
        val routeNetworks = List(src.readInt()) { RouteNetworkRow(src.readUTF(), src.readUTF()) }
        val riderCategories = List(src.readInt()) {
            RiderCategoryRow(
                id = src.readUTF(),
                name = readNullableString(src),
                isDefault = if (src.readBoolean()) src.readBoolean() else null,
                eligibilityUrl = readNullableString(src),
            )
        }
        val timeframes = List(src.readInt()) {
            TimeframeRow(
                groupId = src.readUTF(),
                startSeconds = readNullableInt(src),
                endSeconds = readNullableInt(src),
                serviceId = readNullableString(src),
            )
        }
        val presentFiles = List(src.readInt()) { src.readUTF() }.toSet()
        return FareTables(
            v1Attributes = v1Attributes,
            v1Rules = v1Rules,
            media = media,
            products = products,
            legRules = legRules,
            transferRules = transferRules,
            legJoinRules = legJoinRules,
            areas = areas,
            stopAreas = stopAreas,
            networks = networks,
            routeNetworks = routeNetworks,
            riderCategories = riderCategories,
            timeframes = timeframes,
            presentFiles = presentFiles,
        )
    }

    private fun writeIntArray(out: DataOutput, arr: IntArray) {
        out.writeInt(arr.size)
        for (v in arr) out.writeInt(v)
    }

    private fun readIntArray(src: DataInput): IntArray {
        val size = src.readInt()
        return IntArray(size) { src.readInt() }
    }
}

/** RandomAccessFile → OutputStream 适配(流式写快照)。 */
private class RandomAccessOutputStream(private val raf: java.io.RandomAccessFile) : java.io.OutputStream() {
    override fun write(b: Int) = raf.write(b)

    override fun write(b: ByteArray, off: Int, len: Int) = raf.write(b, off, len)
}

/** 统计已写入字节数(快照头部回填 payload 长度)。 */
private class CountingOutputStream(private val out: java.io.OutputStream) : java.io.OutputStream() {
    var count: Long = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        count++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        count += len
    }

    override fun flush() {
        out.flush()
    }
}
