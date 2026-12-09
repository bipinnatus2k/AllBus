package io.allbus.core.gtfs.ingest

import io.allbus.core.gtfs.csv.CsvReader
import io.allbus.core.gtfs.fare.AreaRow
import io.allbus.core.gtfs.fare.FareAttribute
import io.allbus.core.gtfs.fare.FareEngine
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
import io.allbus.core.gtfs.index.DirectionRec
import io.allbus.core.gtfs.index.FrequencyRec
import io.allbus.core.gtfs.index.GtfsFeedInfo
import io.allbus.core.gtfs.index.GtfsStaticIndex
import io.allbus.core.gtfs.index.IntList
import io.allbus.core.gtfs.index.LevelRec
import io.allbus.core.gtfs.index.PathwayRec
import io.allbus.core.gtfs.index.RouteRec
import io.allbus.core.gtfs.index.StopRec
import io.allbus.core.gtfs.index.StringDictionary
import io.allbus.core.gtfs.index.TripRec
import io.allbus.core.gtfs.time.GtfsTime
import io.allbus.core.gtfs.time.ServiceCalendar
import io.allbus.core.model.FrequencyInfo
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.zip.ZipFile

/** 摄入守卫(docs/gtfs-native.md §17):zip 解压总量与索引内存双上限,超限确定性 Parse。 */
class IngestLimits(
    val maxZipBytes: Long = 200L * 1024 * 1024,
    val maxIndexBytes: Long = 150L * 1024 * 1024,
)

/** 摄入失败载体(错误是值:在 ingest 边界归一为 TransitError.Parse)。 */
private class IngestFailure(val detail: String) : RuntimeException(detail)

/**
 * GTFS 静态包单遍摄入 → 不可变紧凑索引(docs/gtfs-native.md §7/§17):
 * - ZipFile 中央目录随机访问:按依赖序解析(agency/feed_info → routes → stops → trips →
 *   frequencies → calendar(+dates) → stop_times),include.routeTypes 在 trips/stop_times 解析期**下推**;
 * - 文件级跳过:shapes/transfers 不解析(域模型无坐标);frequencies 只留 trip/窗口/headway 三列;
 * - 字典驻留 + 字节级 CSV;嵌套根目录自动定位;坏行计数、单文件跳过率超阈值 → Parse;
 * - 众数 pattern → 预构建 RouteDetail;direction_id 缺失按 headsign 分组派生 "0"/"1"。
 */
@Suppress("LargeClass") // 单遍摄入管线:表解析、模式派生与守卫共享大量局部状态,拆分反而跨函数传递
class GtfsIngestor(private val limits: IngestLimits = IngestLimits()) {
    fun ingest(
        zip: ZipFile,
        zoneOverride: ZoneId? = null,
        includeRouteTypes: Set<Int> = emptySet(),
    ): TransitOutcome<GtfsStaticIndex> = try {
        TransitOutcome.Ok(ingestInner(zip, zoneOverride, includeRouteTypes))
    } catch (e: IngestFailure) {
        TransitOutcome.Err(TransitError.Parse(e.detail))
    } catch (e: Exception) {
        TransitOutcome.Err(TransitError.Parse("摄入失败: ${e.message}"))
    }

    private fun fail(msg: String): Nothing = throw IngestFailure(msg)

    private fun locate(zip: ZipFile): Map<String, Pair<String, Long>> {
        val byName = HashMap<String, Pair<String, Long>>()
        var totalUncompressed = 0L
        for (e in zip.entries().asSequence()) {
            if (e.isDirectory) continue
            val norm = e.name.replace('\\', '/')
            val simple = norm.substringAfterLast('/')
            totalUncompressed += e.size.takeIf { it >= 0 } ?: 0L
            byName[simple] = norm to e.size
        }
        if (totalUncompressed > limits.maxZipBytes) {
            fail("静态包解压总量 ${totalUncompressed / 1024 / 1024}MB 超出上限 ${limits.maxZipBytes / 1024 / 1024}MB")
        }
        return byName
    }

    private fun open(zip: ZipFile, files: Map<String, Pair<String, Long>>, name: String): java.io.InputStream? =
        files[name]?.let { (path, _) -> zip.getInputStream(zip.getEntry(path)) }

    private class Table(val header: List<String>, val rows: List<List<String>>, val path: String) {
        fun col(key: String): Int = header.indexOf(key)
    }

    private fun parseTable(zip: ZipFile, files: Map<String, Pair<String, Long>>, name: String): Table? {
        val stream = open(zip, files, name) ?: return null
        var header: List<String>? = null
        val rows = mutableListOf<List<String>>()
        var bad = 0
        CsvReader().rows(stream) { row ->
            if (header == null) {
                header = row
            } else if (row.size == header.size) {
                rows.add(row)
            } else {
                bad++
            }
        }
        val h = header ?: fail("$name 缺失表头")
        if (rows.isNotEmpty() && bad > rows.size) {
            fail("$name 坏行 $bad/${rows.size} 超过阈值,数据不可信")
        }
        return Table(h, rows, name)
    }

    /** 单元表读取助手:列缺失/空白 → null(所有票价表都是 optional,空值按通配/缺省处理)。 */
    private fun Table.cell(row: List<String>, name: String): String? =
        row.getOrNull(col(name))?.trim()?.takeIf { it.isNotEmpty() }

    private fun Table.int(row: List<String>, name: String): Int? = cell(row, name)?.toIntOrNull()

    /**
     * GTFS Fares v1/v2 全表解析(文件级缺失 = 空;行级非法字段 = null/跳过)。
     * 任何表都不参与线路/站点索引构建,只在摄入尾部挂到索引上供 FareEngine 查询。
     */
    @Suppress("LongMethod", "CyclomaticComplexMethod") // 13 张可选表逐列映射,按文件分段最直观
    private fun parseFareTables(zip: ZipFile, files: Map<String, Pair<String, Long>>): FareTables {
        val present = LinkedHashSet<String>()
        fun table(name: String): Table? {
            if (!files.containsKey(name)) return null
            present.add(name)
            return parseTable(zip, files, name)
        }

        val v1Attributes = table("fare_attributes.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                val id = t.cell(r, "fare_id") ?: return@mapNotNull null
                FareAttribute(
                    fareId = id,
                    priceText = t.cell(r, "price"),
                    price = t.cell(r, "price")?.toDoubleOrNull(),
                    currency = t.cell(r, "currency_type"),
                    paymentMethod = t.int(r, "payment_method")?.takeIf { it in 0..1 },
                    transfers = t.int(r, "transfers")?.takeIf { it in 0..2 },
                    agencyId = t.cell(r, "agency_id"),
                    transferDurationSeconds = t.int(r, "transfer_duration")?.takeIf { it >= 0 },
                )
            }
        }.orEmpty()

        val v1Rules = table("fare_rules.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                FareRule(
                    fareId = t.cell(r, "fare_id") ?: return@mapNotNull null,
                    routeId = t.cell(r, "route_id"),
                    originId = t.cell(r, "origin_id"),
                    destinationId = t.cell(r, "destination_id"),
                    containsId = t.cell(r, "contains_id"),
                )
            }
        }.orEmpty()

        val media = table("fare_media.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                val id = t.cell(r, "fare_media_id") ?: return@mapNotNull null
                FareMediaRow(id, t.cell(r, "fare_media_name"), t.int(r, "fare_media_type")?.takeIf { it in 0..4 })
            }
        }.orEmpty()

        val products = table("fare_products.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                val id = t.cell(r, "fare_product_id") ?: return@mapNotNull null
                FareProductRow(
                    id = id,
                    name = t.cell(r, "fare_product_name"),
                    riderCategoryId = t.cell(r, "rider_category_id"),
                    mediaId = t.cell(r, "fare_media_id"),
                    amountText = t.cell(r, "amount"),
                    amount = t.cell(r, "amount")?.toDoubleOrNull(),
                    currency = t.cell(r, "currency"),
                )
            }
        }.orEmpty()

        val legRules = table("fare_leg_rules.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                FareLegRuleRow(
                    legGroupId = t.cell(r, "leg_group_id"),
                    networkId = t.cell(r, "network_id"),
                    fromAreaId = t.cell(r, "from_area_id"),
                    toAreaId = t.cell(r, "to_area_id"),
                    fromTimeframeGroupId = t.cell(r, "from_timeframe_group_id"),
                    toTimeframeGroupId = t.cell(r, "to_timeframe_group_id"),
                    fareProductId = t.cell(r, "fare_product_id") ?: return@mapNotNull null,
                    rulePriority = t.int(r, "rule_priority")?.takeIf { it >= 0 },
                )
            }
        }.orEmpty()

        val transferRules = table("fare_transfer_rules.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                val count = t.int(r, "transfer_count")
                FareTransferRuleRow(
                    fromLegGroupId = t.cell(r, "from_leg_group_id"),
                    toLegGroupId = t.cell(r, "to_leg_group_id"),
                    transferCount = when {
                        count == null -> null
                        count == -1 || count >= 1 -> count
                        else -> null // 0/负值非法 → 视为未声明(宽容)
                    },
                    durationLimitSeconds = t.int(r, "duration_limit")?.takeIf { it > 0 },
                    durationLimitType = t.int(r, "duration_limit_type")?.takeIf { it in 0..3 },
                    fareTransferType = t.int(r, "fare_transfer_type")?.takeIf { it in 0..2 },
                    fareProductId = t.cell(r, "fare_product_id"),
                )
            }
        }.orEmpty()

        val legJoinRules = table("fare_leg_join_rules.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                val row = FareLegJoinRuleRow(
                    fromNetworkId = t.cell(r, "from_network_id"),
                    toNetworkId = t.cell(r, "to_network_id"),
                    fromStopId = t.cell(r, "from_stop_id"),
                    toStopId = t.cell(r, "to_stop_id"),
                )
                row.takeIf {
                    it.fromNetworkId != null || it.toNetworkId != null || it.fromStopId != null || it.toStopId != null
                }
            }
        }.orEmpty()

        val areas = table("areas.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                t.cell(r, "area_id")?.let { AreaRow(it, t.cell(r, "area_name")) }
            }
        }.orEmpty()

        val stopAreas = table("stop_areas.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                val area = t.cell(r, "area_id") ?: return@mapNotNull null
                val stop = t.cell(r, "stop_id") ?: return@mapNotNull null
                StopAreaRow(area, stop)
            }
        }.orEmpty()

        val networks = table("networks.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                t.cell(r, "network_id")?.let { NetworkRow(it, t.cell(r, "network_name")) }
            }
        }.orEmpty()

        val routeNetworks = table("route_networks.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                val network = t.cell(r, "network_id") ?: return@mapNotNull null
                val route = t.cell(r, "route_id") ?: return@mapNotNull null
                RouteNetworkRow(network, route)
            }
        }.orEmpty()

        val riderCategories = table("rider_categories.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                val id = t.cell(r, "rider_category_id") ?: return@mapNotNull null
                val default = when (t.cell(r, "is_default_fare_category")) {
                    "1" -> true
                    "0", null -> false
                    else -> null
                }
                RiderCategoryRow(id, t.cell(r, "rider_category_name"), default, t.cell(r, "eligibility_url"))
            }
        }.orEmpty()

        val timeframes = table("timeframes.txt")?.let { t ->
            t.rows.mapNotNull { r ->
                val group = t.cell(r, "timeframe_group_id") ?: return@mapNotNull null
                TimeframeRow(
                    groupId = group,
                    startSeconds = FareEngine.timeframeSeconds(t.cell(r, "start_time")),
                    endSeconds = FareEngine.timeframeSeconds(t.cell(r, "end_time")),
                    serviceId = t.cell(r, "service_id"),
                )
            }
        }.orEmpty()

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
            presentFiles = present,
        )
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth")
    // 纯摄入管线:格式分支密集,拆分会跨函数传递大量局部状态
    private fun ingestInner(
        zip: ZipFile,
        zoneOverride: ZoneId?,
        includeRouteTypes: Set<Int>,
    ): GtfsStaticIndex {
        val files = locate(zip)
        val dict = StringDictionary()

        // ── agency / feed_info ──
        var agencyName: String? = null
        var timezone = ZoneId.of("UTC")
        // agency_id → 名称(多机构 feed:routes.agency_id 逐线路解析进 RouteRec)
        val agencyNamesById = HashMap<String, String>()
        parseTable(zip, files, "agency.txt")?.let { t ->
            val idC = t.col("agency_id")
            val nameC = t.col("agency_name")
            val tzC = t.col("agency_timezone")
            // 首行优先:agency_name 与 timezone 都取首个有效值(与 firstOrNull 时代语义一致)
            t.rows.forEach { r ->
                val name = r.getOrNull(nameC)?.takeIf { it.isNotBlank() }
                if (name != null) {
                    if (agencyName == null) agencyName = name
                    r.getOrNull(idC)?.takeIf { it.isNotBlank() }?.let { agencyNamesById.putIfAbsent(it, name) }
                }
                r.getOrNull(tzC)?.takeIf { it.isNotBlank() }?.let { tz ->
                    runCatching { ZoneId.of(tz) }.getOrNull()?.let { if (timezone == ZoneId.of("UTC")) timezone = it }
                }
            }
        }
        var feedVersion: String? = null
        parseTable(zip, files, "feed_info.txt")?.let { t ->
            feedVersion = t.rows.firstOrNull()?.getOrNull(t.col("feed_version"))
        }
        zoneOverride?.let { timezone = it }
        // ── fares v1/v2(可选表;不参与线路/站点索引构建) ──
        val fareTables = parseFareTables(zip, files)
        val routeFareEngine = FareEngine(fareTables, calendar = null, zone = timezone)
        // ── routes(必需;include.routeTypes 过滤在源头生效) ──
        val routesTable = parseTable(zip, files, "routes.txt") ?: fail("routes.txt 缺失")
        val routes = ArrayList<RouteRec>()
        val routeIdxByIdRef = HashMap<Int, Int>()
        routesTable.rows.forEach { r ->
            val id = r.getOrNull(routesTable.col("route_id")) ?: return@forEach
            val type = r.getOrNull(routesTable.col("route_type"))?.toIntOrNull() ?: return@forEach
            if (includeRouteTypes.isNotEmpty() && type !in includeRouteTypes) return@forEach
            val idRef = dict.intern(id)
            if (routeIdxByIdRef.containsKey(idRef)) fail("重复 route_id: $id(GTFS 要求 feed 内唯一)")
            val shortName = r.getOrNull(routesTable.col("route_short_name"))?.takeIf { it.isNotBlank() }
            val longName = r.getOrNull(routesTable.col("route_long_name"))?.takeIf { it.isNotBlank() }
            val name = shortName ?: longName ?: id
            val agencyId = r.getOrNull(routesTable.col("agency_id"))?.takeIf { it.isNotBlank() }
            val idx = routes.size
            routes.add(
                RouteRec(
                    idRef = idRef,
                    name = name,
                    longName = longName,
                    searchKey = "${id.lowercase()} ${name.lowercase()} ${longName?.lowercase() ?: ""}".trim(),
                    routeTypeCode = type,
                    agencyId = agencyId,
                    agencyName = agencyId?.let(agencyNamesById::get) ?: agencyName,
                    fareInfo = routeFareEngine.summaryForRoute(io.allbus.core.model.RouteId(id)),
                ),
            )
            routeIdxByIdRef[idRef] = idx
        }

        // ── stops(location_type 0..4 全收;层级/站台/无障碍字段解析) ──
        val stopDrafts = ArrayList<StopDraft>()
        val stopIdxByIdRef = HashMap<Int, Int>()
        parseTable(zip, files, "stops.txt")?.let { t ->
            val idC = t.col("stop_id")
            val nameC = t.col("stop_name")
            val latC = t.col("stop_lat")
            val lonC = t.col("stop_lon")
            val locC = t.col("location_type")
            val parentC = t.col("parent_station")
            val platformC = t.col("platform_code")
            val codeC = t.col("stop_code")
            val descC = t.col("stop_desc")
            val urlC = t.col("stop_url")
            val ttsC = t.col("tts_stop_name")
            val zoneC = t.col("zone_id")
            val tzC = t.col("stop_timezone")
            val wheelchairC = t.col("wheelchair_boarding")
            val levelC = t.col("level_id")
            val accessC = t.col("stop_access")
            t.rows.forEach { r ->
                val id = r.getOrNull(idC)?.takeIf { it.isNotBlank() } ?: return@forEach
                val loc = r.getOrNull(locC)?.toIntOrNull() ?: 0
                if (loc !in 0..4) return@forEach // GTFS 0..4 之外的 location_type 视为坏行
                val idRef = dict.intern(id)
                if (stopIdxByIdRef.containsKey(idRef)) return@forEach // 重复 stop_id 跳过计数
                val name = r.getOrNull(nameC)?.takeIf { it.isNotBlank() } ?: id
                val lat = r.getOrNull(latC)?.toDoubleOrNull()
                val lon = r.getOrNull(lonC)?.toDoubleOrNull()
                val stopCode = r.getOrNull(codeC)?.takeIf { it.isNotBlank() }
                val parentRaw = r.getOrNull(parentC)?.takeIf { it.isNotBlank() }
                stopDrafts.add(
                    StopDraft(
                        idRef = idRef,
                        name = name,
                        searchKey = listOfNotNull(id, name, stopCode)
                            .joinToString(" ") { it.lowercase() },
                        position = if (lat != null && lon != null) GeoPoint(lat, lon) else null,
                        locationType = loc,
                        parentIdRef = parentRaw?.let { dict.intern(it) } ?: -1,
                        platformCode = r.getOrNull(platformC)?.takeIf { it.isNotBlank() },
                        stopCode = stopCode,
                        description = r.getOrNull(descC)?.takeIf { it.isNotBlank() },
                        url = r.getOrNull(urlC)?.takeIf { it.isNotBlank() },
                        ttsName = r.getOrNull(ttsC)?.takeIf { it.isNotBlank() },
                        zoneId = r.getOrNull(zoneC)?.takeIf { it.isNotBlank() },
                        timezone = r.getOrNull(tzC)?.takeIf { it.isNotBlank() },
                        wheelchair = r.getOrNull(wheelchairC)?.toIntOrNull()?.coerceIn(0, 2) ?: 0,
                        levelId = r.getOrNull(levelC)?.takeIf { it.isNotBlank() },
                        stopAccess = r.getOrNull(accessC)?.takeIf { it.isNotBlank() },
                    ),
                )
                stopIdxByIdRef[idRef] = stopDrafts.size - 1
            }
        }
        // parent_station 在全部 stops 解析后解析为父站下标;父站缺失时保留原始 id(回退展示)
        val stops = Array(stopDrafts.size) { i ->
            val d = stopDrafts[i]
            StopRec(
                idRef = d.idRef,
                name = d.name,
                searchKey = d.searchKey,
                position = d.position,
                locationType = d.locationType,
                parentRef = if (d.parentIdRef >= 0) stopIdxByIdRef[d.parentIdRef] ?: -1 else -1,
                parentRawRef = d.parentIdRef,
                platformCode = d.platformCode,
                stopCode = d.stopCode,
                description = d.description,
                url = d.url,
                ttsName = d.ttsName,
                zoneId = d.zoneId,
                timezone = d.timezone,
                wheelchair = d.wheelchair,
                levelId = d.levelId,
                stopAccess = d.stopAccess,
            )
        }

        // ── pathways.txt / levels.txt(可缺省;坏行/空 id 跳过) ──
        val pathways = ArrayList<PathwayRec>()
        parseTable(zip, files, "pathways.txt")?.let { t ->
            val idC = t.col("pathway_id")
            val fromC = t.col("from_stop_id")
            val toC = t.col("to_stop_id")
            val modeC = t.col("pathway_mode")
            val bidirC = t.col("is_bidirectional")
            val lengthC = t.col("length")
            val timeC = t.col("traversal_time")
            val stairC = t.col("stair_count")
            val slopeC = t.col("max_slope")
            val widthC = t.col("min_width")
            val signC = t.col("signposted_as")
            val revSignC = t.col("reversed_signposted_as")
            val seen = HashSet<String>()
            t.rows.forEach { r ->
                val id = r.getOrNull(idC)?.takeIf { it.isNotBlank() } ?: return@forEach
                if (!seen.add(id)) return@forEach
                val fromRaw = r.getOrNull(fromC)?.takeIf { it.isNotBlank() } ?: return@forEach
                val toRaw = r.getOrNull(toC)?.takeIf { it.isNotBlank() } ?: return@forEach
                val fromRef = dict.intern(fromRaw)
                val toRef = dict.intern(toRaw)
                pathways.add(
                    PathwayRec(
                        id = id,
                        fromIdRef = fromRef,
                        toIdRef = toRef,
                        fromStopIdx = stopIdxByIdRef[fromRef] ?: -1,
                        toStopIdx = stopIdxByIdRef[toRef] ?: -1,
                        mode = r.getOrNull(modeC)?.toIntOrNull()?.takeIf { it in 1..7 } ?: 0,
                        isBidirectional = r.getOrNull(bidirC)?.trim() == "1",
                        lengthMeters = r.getOrNull(lengthC)?.toDoubleOrNull()?.takeIf { it >= 0 },
                        traversalTimeSeconds = r.getOrNull(timeC)?.toIntOrNull()?.takeIf { it >= 0 },
                        stairCount = r.getOrNull(stairC)?.toIntOrNull()?.takeIf { it >= 0 },
                        maxSlope = r.getOrNull(slopeC)?.toDoubleOrNull(),
                        minWidth = r.getOrNull(widthC)?.toDoubleOrNull()?.takeIf { it >= 0 },
                        signpostedAs = r.getOrNull(signC)?.takeIf { it.isNotBlank() },
                        reversedSignpostedAs = r.getOrNull(revSignC)?.takeIf { it.isNotBlank() },
                    ),
                )
            }
        }
        val levels = ArrayList<LevelRec>()
        parseTable(zip, files, "levels.txt")?.let { t ->
            val idC = t.col("level_id")
            val indexC = t.col("level_index")
            val nameC = t.col("level_name")
            val seen = HashSet<String>()
            t.rows.forEach { r ->
                val id = r.getOrNull(idC)?.takeIf { it.isNotBlank() } ?: return@forEach
                if (!seen.add(id)) return@forEach
                levels.add(
                    LevelRec(
                        id = id,
                        index = r.getOrNull(indexC)?.toDoubleOrNull(),
                        name = r.getOrNull(nameC)?.takeIf { it.isNotBlank() },
                    ),
                )
            }
        }

        // ── trips(include 过滤下推:route 已剔除 → 行程剔除) ──
        val trips = ArrayList<TripRec>()
        val tripIdxByIdRef = HashMap<Int, Int>()
        val headsigns = ArrayList<Int>() // tripIdx → headsignRef(-1 缺)
        val explicitDir = ArrayList<String?>() // tripIdx → 原始 direction_id(null = 缺失)
        parseTable(zip, files, "trips.txt")?.let { t ->
            val idC = t.col("trip_id")
            val routeC = t.col("route_id")
            val dirC = t.col("direction_id")
            val headC = t.col("trip_headsign")
            val svcC = t.col("service_id")
            t.rows.forEach { r ->
                val id = r.getOrNull(idC) ?: return@forEach
                val routeId = r.getOrNull(routeC) ?: return@forEach
                val routeIdx = routeIdxByIdRef[dict.intern(routeId)] ?: return@forEach // 线路被过滤/未知 → 下推剔除
                val idRef = dict.intern(id)
                if (tripIdxByIdRef.containsKey(idRef)) return@forEach
                val svc = r.getOrNull(svcC)?.takeIf { it.isNotBlank() }?.let { dict.intern(it) } ?: -1
                // serviceIdx 字段暂存 service_id 字典引用,calendar 构建后重映射为日历稠密索引
                trips.add(TripRec(idRef = idRef, routeIdx = routeIdx, directionIdx = -1, serviceIdx = svc))
                tripIdxByIdRef[idRef] = trips.size - 1
                headsigns.add(r.getOrNull(headC)?.takeIf { it.isNotBlank() }?.let { dict.intern(it) } ?: -1)
                explicitDir.add(r.getOrNull(dirC)?.takeIf { it.isNotBlank() })
            }
        }

        // ── frequencies.txt(可选;逐行宽容:未知 trip/非法时刻/headway<=0/空窗口跳过) ──
        val frequencies = ArrayList<FrequencyRec>()
        val freqRowsByTrip = HashMap<Int, MutableList<FrequencyRec>>()
        parseTable(zip, files, "frequencies.txt")?.let { t ->
            val tripC = t.col("trip_id")
            val startC = t.col("start_time")
            val endC = t.col("end_time")
            val headwayC = t.col("headway_secs")
            t.rows.forEach { r ->
                val rawTripId = r.getOrNull(tripC)?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
                val tripIdx = tripIdxByIdRef[dict.intern(rawTripId)] ?: return@forEach
                val start = r.getOrNull(startC)?.let { GtfsTime.seconds(it.trim()) } ?: return@forEach
                val end = r.getOrNull(endC)?.let { GtfsTime.seconds(it.trim()) } ?: return@forEach
                val headway = r.getOrNull(headwayC)?.trim()?.toIntOrNull() ?: return@forEach
                // exact_times 无消费方:频率制按 headway 语义展开(end 独占,非法窗口跳过)
                if (headway <= 0 || end <= start) return@forEach
                val rec = FrequencyRec(tripIdx = tripIdx, startSec = start, endSec = end, headwaySec = headway)
                frequencies.add(rec)
                freqRowsByTrip.getOrPut(tripIdx) { mutableListOf() }.add(rec)
            }
        }
        frequencies.sortWith(compareBy({ it.tripIdx }, { it.startSec }))

        // ── calendar + calendar_dates(bitset 预计算,docs §17 L5) ──
        val calBuilder = ServiceCalendar.builder()
        parseTable(zip, files, "calendar.txt")?.let { t ->
            val idC = t.col("service_id")
            val days = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
                .map { t.col(it) }
            val startC = t.col("start_date")
            val endC = t.col("end_date")
            t.rows.forEach { r ->
                val id = r.getOrNull(idC) ?: return@forEach
                val start = parseGtfsDate(r.getOrNull(startC)) ?: return@forEach
                val end = parseGtfsDate(r.getOrNull(endC)) ?: return@forEach
                val flags = days.map { c -> r.getOrNull(c)?.trim() == "1" }
                calBuilder.addService(id, flags[0], flags[1], flags[2], flags[3], flags[4], flags[5], flags[6], start, end)
            }
        }
        parseTable(zip, files, "calendar_dates.txt")?.let { t ->
            val idC = t.col("service_id")
            val dateC = t.col("date")
            val exC = t.col("exception_type")
            t.rows.forEach { r ->
                val id = r.getOrNull(idC) ?: return@forEach
                val date = parseGtfsDate(r.getOrNull(dateC)) ?: return@forEach
                val added = r.getOrNull(exC) == "1"
                calBuilder.addException(id, date, added)
            }
        }
        val calendar = calBuilder.build()
        // trips 暂存于 serviceIdx 的 service_id 字典引用 → 服务日历稠密索引(-1 = 无服务)
        for (t in trips.indices) {
            val ref = trips[t].serviceIdx
            trips[t] = trips[t].copy(serviceIdx = if (ref < 0) -1 else calendar.indexOf(dict[ref]))
        }

        // ── stop_times → CSR(按 trip 分段);未知 trip/未收录 stop 的行跳过计数 ──
        // 全表最大的一张:流式消费,不落 List<List<String>>(大 feed 可省数百 MB 峰值)
        val rowTrip = IntList()
        val rowStop = IntList()
        val rowSeq = IntList()
        val rowArr = IntList()
        val rowDep = IntList()
        open(zip, files, "stop_times.txt")?.let { stream ->
            var header: List<String>? = null
            var headerSize = 0
            var tripC = -1
            var stopC = -1
            var seqC = -1
            var arrC = -1
            var depC = -1
            var good = 0
            var bad = 0
            CsvReader().rows(stream) { r ->
                if (header == null) {
                    header = r
                    headerSize = r.size
                    tripC = r.indexOf("trip_id")
                    stopC = r.indexOf("stop_id")
                    seqC = r.indexOf("stop_sequence")
                    arrC = r.indexOf("arrival_time")
                    depC = r.indexOf("departure_time")
                } else if (r.size != headerSize) {
                    bad++
                } else {
                    good++
                    val tripIdx = r.getOrNull(tripC)?.let { tripIdxByIdRef[dict.intern(it)] }
                    val stopId = r.getOrNull(stopC)
                    val stopIdx = stopId?.let { stopIdxByIdRef[dict.intern(it)] }
                    if (tripIdx != null && stopIdx != null) {
                        val arr = r.getOrNull(arrC)?.let { GtfsTime.seconds(it) } ?: -1
                        val dep = r.getOrNull(depC)?.let { GtfsTime.seconds(it) } ?: -1
                        // 无时刻行(GTFS 允许中间站缺时刻)仅当两侧都缺才丢
                        if (arr >= 0 || dep >= 0) {
                            rowTrip.add(tripIdx)
                            rowStop.add(stopIdx)
                            rowSeq.add(r.getOrNull(seqC)?.toIntOrNull() ?: -1)
                            rowArr.add(arr)
                            rowDep.add(dep)
                        }
                    }
                }
            }
            if (good > 0 && bad > good) fail("stop_times.txt 坏行 $bad/$good 超过阈值,数据不可信")
        }
        val rowCount = rowTrip.size
        // 计数排序 → CSR(桶计数 O(n))
        val tripStart = IntArray(trips.size + 1)
        for (i in 0 until rowCount) tripStart[rowTrip.get(i) + 1]++
        for (t in 1..trips.size) tripStart[t] += tripStart[t - 1]
        val rowStopF = IntArray(rowCount)
        val rowSeqF = IntArray(rowCount)
        val rowArrF = IntArray(rowCount)
        val rowDepF = IntArray(rowCount)
        val cursor = tripStart.copyOf(trips.size)
        for (i in 0 until rowCount) {
            val t = rowTrip.get(i)
            val pos = cursor[t]++
            rowStopF[pos] = rowStop.get(i)
            rowSeqF[pos] = rowSeq.get(i)
            rowArrF[pos] = rowArr.get(i)
            rowDepF[pos] = rowDep.get(i)
        }

        // ── pattern 指纹:先于方向派生,便于无 direction_id/headsign 的 feed 按走向推断方向 ──
        class PatternAcc(val stops: IntArray, var count: Int = 0, val trips: IntList = IntList())
        val patternByTrip = IntArray(trips.size) { -1 } // tripIdx → patternIdx
        // 哈希桶 → patternIdx:命中时逐元素比较 IntArray,避免每 trip 构造 List<Int>(Integer 装箱)
        val patternByHash = HashMap<Int, MutableList<Int>>()
        val patternAccs = ArrayList<PatternAcc>()
        for (t in trips.indices) {
            val from = tripStart[t]
            val to = tripStart[t + 1]
            if (to - from == 0) continue
            val hash = patternHash(rowStopF, from, to)
            val bucket = patternByHash.getOrPut(hash) { mutableListOf() }
            var idx = -1
            for (p in bucket) {
                val stops = patternAccs[p].stops
                if (stops.size == to - from && patternEquals(stops, rowStopF, from)) {
                    idx = p
                    break
                }
            }
            if (idx < 0) {
                idx = patternAccs.size
                bucket.add(idx)
                patternAccs.add(PatternAcc(rowStopF.copyOfRange(from, to)))
            }
            patternAccs[idx].count++
            patternAccs[idx].trips.add(t)
            patternByTrip[t] = idx
        }

        // ── 方向派生:explicit direction_id → headsign 分组 → pattern 首末站走向推断 ──
        // tripIdx → (routeIdx, dirLabel)
        val dirLabelOf = arrayOfNulls<String>(trips.size)
        val tripsByRoute = HashMap<Int, MutableList<Int>>()
        for (t in trips.indices) tripsByRoute.getOrPut(trips[t].routeIdx) { mutableListOf() }.add(t)
        for ((routeIdx, tripIdxs) in tripsByRoute) {
            val explicit = tripIdxs.mapNotNull { t -> explicitDir[t]?.let { t to it } }
            val missing = tripIdxs.filter { explicitDir[it] == null }
            explicit.forEach { (t, label) -> dirLabelOf[t] = label }
            if (missing.isNotEmpty()) {
                // 按 headsign 分组,组大小降序派生 "0"/"1";多余组并入 "1"
                val groups = LinkedHashMap<Int, Int>() // headsignRef → count
                for (t in missing) {
                    val h = headsigns[t]
                    if (h >= 0) groups[h] = (groups[h] ?: 0) + 1
                }
                if (groups.isEmpty()) {
                    // 无方向、无 headsign(真实欧洲小城市常见):按众数 pattern 首末站推断走向。
                    // 起点=众数首站或终点=众数首站 → "0";起点/终点=众数末站 → "1"。
                    val anchor = tripIdxs.asSequence()
                        .map { patternByTrip[it] }
                        .filter { it >= 0 }
                        .groupingBy { it }.eachCount()
                        .maxByOrNull { it.value }?.key
                        ?.let { patternAccs[it] }
                    if (anchor != null && anchor.stops.size >= 2) {
                        val anchorFirst = anchor.stops.first()
                        val anchorLast = anchor.stops.last()
                        for (t in missing) {
                            val p = patternByTrip[t].takeIf { it >= 0 }?.let { patternAccs[it].stops } ?: continue
                            dirLabelOf[t] = when {
                                p.first() == anchorFirst -> "0"
                                p.first() == anchorLast -> "1"
                                p.last() == anchorFirst -> "0"
                                p.last() == anchorLast -> "1"
                                else -> "0"
                            }
                        }
                    } else {
                        for (t in missing) dirLabelOf[t] = "0"
                    }
                } else {
                    val ordered = groups.entries.sortedByDescending { it.value }
                    val headsignToLabel = HashMap<Int, String>()
                    ordered.forEachIndexed { i, (h, _) -> headsignToLabel[h] = if (i == 0) "0" else "1" }
                    val noHeadsignLabel = "1"
                    for (t in missing) {
                        val h = headsigns[t]
                        dirLabelOf[t] = if (h >= 0) headsignToLabel[h] ?: "1" else noHeadsignLabel
                    }
                }
            }
        }

        // (routeIdx, dirLabel) → 众数 patternAcc
        // (routeIdx, dirLabel) 二级表:避免每 trip 构造 Pair 键
        val modalByRoute = HashMap<Int, HashMap<String, PatternAcc>>()
        val dirHDCByRoute = HashMap<Int, HashMap<String, HashMap<Int, Int>>>()
        for (t in trips.indices) {
            val p = patternByTrip[t]
            if (p < 0) continue
            val routeIdx = trips[t].routeIdx
            val label = dirLabelOf[t]!!
            val acc = patternAccs[p]
            val byLabel = modalByRoute.getOrPut(routeIdx) { HashMap() }
            val cur = byLabel[label]
            if (cur == null || acc.count > cur.count) byLabel[label] = acc
            val h = headsigns[t]
            if (h >= 0) {
                val counts = dirHDCByRoute.getOrPut(routeIdx) { HashMap() }
                    .getOrPut(label) { HashMap() }
                counts[h] = (counts[h] ?: 0) + 1
            }
        }

        // ── 方向记录 + 预构建 RouteDetail(方向名 = 最常见 headsign;first/last = 众数 pattern 首站 min/max) ──
        val detailByRoute = HashMap<Int, RouteDetail>()
        for ((routeIdx, tripIdxs) in tripsByRoute) {
            val labels = tripIdxs.mapNotNull { dirLabelOf[it] }.distinct()
            if (labels.isEmpty()) continue
            val routeRec = routes[routeIdx]
            val orderedLabels = labels.sortedBy { it } // "0","1",其他按字典序
            for ((di, label) in orderedLabels.withIndex()) {
                val acc = modalByRoute[routeIdx]?.get(label)
                val stopsArr = acc?.stops ?: IntArray(0)
                // 方向名:方向内最常见非空 headsign;缺 → 方向 N
                val hd = dirHDCByRoute[routeIdx]?.get(label)?.maxByOrNull { it.value }?.let { dict[it.key] }
                val dirName = hd ?: "方向 ${di + 1}"
                // first/last:众数 pattern 各 trip 首站出发秒 min/max
                var firstSec = Int.MAX_VALUE
                var lastSec = Int.MIN_VALUE
                if (acc != null) {
                    for (ti in 0 until acc.trips.size) {
                        val t = acc.trips.get(ti)
                        val from = tripStart[t]
                        val dep = rowDepF[from].takeIf { it >= 0 } ?: rowArrF[from]
                        if (dep >= 0) {
                            if (dep < firstSec) firstSec = dep
                            if (dep > lastSec) lastSec = dep
                        }
                    }
                }
                // 方向级 headway 摘要:方向内所有频率行的 min/max(单一值直接给 headwaySeconds)
                var freqMin = Int.MAX_VALUE
                var freqMax = Int.MIN_VALUE
                for (t in tripIdxs) {
                    if (dirLabelOf[t] != label) continue
                    val rows = freqRowsByTrip[t] ?: continue
                    for (f in rows) {
                        if (f.headwaySec < freqMin) freqMin = f.headwaySec
                        if (f.headwaySec > freqMax) freqMax = f.headwaySec
                    }
                }
                routeRec.directions.add(
                    DirectionRec(
                        label = label,
                        name = dirName,
                        modalStops = stopsArr,
                        firstSec = if (firstSec == Int.MAX_VALUE) -1 else firstSec,
                        lastSec = if (lastSec == Int.MIN_VALUE) -1 else lastSec,
                        fareInfo = routeRec.fareInfo,
                        frequency = if (freqMin == Int.MAX_VALUE) {
                            null
                        } else {
                            FrequencyInfo(
                                headwaySeconds = freqMin.takeIf { freqMin == freqMax },
                                headwayMinSeconds = freqMin,
                                headwayMaxSeconds = freqMax,
                            )
                        },
                    ),
                )
            }
            // tripIdx → directionIdx 回填
            for (t in tripIdxs) {
                val label = dirLabelOf[t] ?: continue
                val di = routeRec.directions.indexOfFirst { it.label == label }
                if (di >= 0) trips[t] = trips[t].copy(directionIdx = di)
            }
            // 预构建 RouteDetail(与快照加载共用同一构建函数)
            detailByRoute[routeIdx] =
                io.allbus.core.gtfs.index.buildRouteDetail(dict, routeRec, stops)
        }

        // ── stop → trip 倒排 CSR ──
        val invOffsets = IntArray(stops.size + 1)
        for (i in 0 until rowCount) invOffsets[rowStopF[i] + 1]++
        for (s in 1..stops.size) invOffsets[s] += invOffsets[s - 1]
        val invTrip = IntArray(rowCount)
        val invPos = IntArray(rowCount)
        val invCursor = invOffsets.copyOf(stops.size)
        // 倒排按 trip 文件序稳定填充
        for (t in trips.indices) {
            for (pos in tripStart[t] until tripStart[t + 1]) {
                val s = rowStopF[pos]
                val slot = invCursor[s]++
                invTrip[slot] = t
                invPos[slot] = pos - tripStart[t]
            }
        }

        // ── 内存守卫 ──
        val estimated = dict.estimatedBytes() +
            (rowCount * 16L) + (routes.size * 128L) + (stops.size * 160L) + (trips.size * 64L) +
            (pathways.size * 128L) + (levels.size * 64L) +
            (invTrip.size * 8L)
        if (estimated > limits.maxIndexBytes) {
            fail("索引内存估算 ${estimated / 1024 / 1024}MB 超出上限 ${limits.maxIndexBytes / 1024 / 1024}MB;建议 include 过滤或使用桌面端 Dev Server")
        }

        val routeDetailMap = HashMap<String, RouteDetail>(detailByRoute.size)
        val routeIdxMap = HashMap<String, Int>(detailByRoute.size)
        val stopIdxMap = HashMap<String, Int>(stops.size)
        val tripIdxMap = HashMap<String, Int>(trips.size)
        detailByRoute.forEach { (idx, detail) ->
            val rawId = dict[routes[idx].idRef]
            routeDetailMap[rawId] = detail
            routeIdxMap[rawId] = idx
        }
        stops.forEachIndexed { idx, s -> stopIdxMap[dict[s.idRef]] = idx }
        trips.forEachIndexed { idx, t -> tripIdxMap[dict[t.idRef]] = idx }

        return GtfsStaticIndex(
            feedInfo = GtfsFeedInfo(
                agencyName = agencyName,
                timezone = timezone,
                feedVersion = feedVersion,
                routeCount = routes.size,
                stopCount = stops.size,
                tripCount = trips.size,
            ),
            dict = dict,
            routes = routes.toTypedArray(),
            stops = stops,
            pathways = pathways.toTypedArray(),
            levels = levels.toTypedArray(),
            trips = trips.toTypedArray(),
            routeDetailByRawId = routeDetailMap,
            routeIdxByRawId = routeIdxMap,
            stopIdxByRawId = stopIdxMap,
            tripIdxByRawId = tripIdxMap,
            calendar = calendar,
            tripStart = tripStart,
            rowStop = rowStopF,
            rowSeq = rowSeqF,
            rowArr = rowArrF,
            rowDep = rowDepF,
            invOffsets = invOffsets,
            invTrip = invTrip,
            invPos = invPos,
            fareTables = fareTables.takeUnless { it.isEmpty },
            frequencies = frequencies.toTypedArray(),
        )
    }

    /** ≥24h 的服务日秒归一为当日 "HH:mm" 时刻(25:00 → 01:00)。 */
    private fun parseGtfsDate(raw: String?): LocalDate? {
        if (raw == null || raw.length != 8) return null
        return runCatching {
            LocalDate.of(raw.substring(0, 4).toInt(), raw.substring(4, 6).toInt(), raw.substring(6, 8).toInt())
        }.getOrNull()
    }
}

private const val FNV_OFFSET = -0x61c88647
private const val FNV_PRIME = 16777619

/** stops.txt 单行原始值;parent_station 待全表解析后再落父站下标。 */
private class StopDraft(
    val idRef: Int,
    val name: String,
    val searchKey: String,
    val position: GeoPoint?,
    val locationType: Int,
    val parentIdRef: Int,
    val platformCode: String?,
    val stopCode: String?,
    val description: String?,
    val url: String?,
    val ttsName: String?,
    val zoneId: String?,
    val timezone: String?,
    val wheelchair: Int,
    val levelId: String?,
    val stopAccess: String?,
)

/** FNV-1a 风格哈希(rowStopF[from until to]);碰撞由 [patternEquals] 兜底。 */
private fun patternHash(values: IntArray, from: Int, to: Int): Int {
    var h = FNV_OFFSET
    for (i in from until to) {
        h = h xor values[i]
        h *= FNV_PRIME
    }
    return h
}

/** 与 [patternHash] 配套的逐元素比较(仅哈希碰撞时执行)。 */
private fun patternEquals(pattern: IntArray, values: IntArray, from: Int): Boolean {
    for (i in pattern.indices) if (pattern[i] != values[from + i]) return false
    return true
}
