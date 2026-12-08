package io.allbus.core.gtfs.ingest

import io.allbus.core.gtfs.index.GtfsStaticIndex
import io.allbus.core.model.TransitOutcome
import java.util.zip.ZipFile

/**
 * 站点层级/路径/楼层测试包:在 mini feed 上叠加 GTFS stops.parent_station、
 * pathways.txt 与 levels.txt(空间层与时间层解耦,默认 mini 包仍无这两张表)。
 */
object StationHierarchyFixtures {

    private fun csv(vararg rows: List<String>): String =
        buildString { rows.forEach { append(it.joinToString(",")).append('\n') } }

    private val stopsHeader = listOf(
        "stop_id", "stop_name", "stop_lat", "stop_lon", "location_type", "parent_station",
        "platform_code", "stop_code", "stop_desc", "stop_url", "tts_stop_name", "zone_id",
        "stop_timezone", "wheelchair_boarding", "level_id", "stop_access",
    )

    /** 车站 S0 → 站台 S1-S4；S1 下挂上客点 S5；S0 另挂出入口 E1 与换乘节点 N1；P9 父站缺失。 */
    val STOPS: String = csv(
        stopsHeader,
        listOf("S0", "枢纽中心", "31.20", "121.40", "1", "", "", "", "", "", "", "", "", "1", "L0", "2"),
        listOf(
            "S1", "东广场", "31.21", "121.41", "0", "S0", "A", "1001", "东侧广场",
            "https://example.org/s1", "东广场", "zone-a", "Asia/Shanghai", "1", "L1", "2",
        ),
        listOf("S2", "市政府", "31.22", "121.42", "0", "S0", "B", "1002", "", "", "", "", "Asia/Shanghai", "2", "L1", ""),
        listOf("S3", "西广场", "31.23", "121.43", "0", "S0", "C", "1003", "", "", "", "", "", "0", "L2", ""),
        listOf("S4", "南门", "31.24", "121.44", "0", "S0", "D", "1004", "", "", "", "", "", "0", "", ""),
        listOf("S5", "S5 上客点", "31.231", "121.431", "4", "S1", "", "", "", "", "", "", "", "0", "", "1"),
        listOf("E1", "北出入口", "31.205", "121.405", "2", "S0", "", "", "", "", "", "", "", "1", "L0", ""),
        listOf("N1", "换乘节点", "31.206", "121.406", "3", "S0", "", "", "", "", "", "", "", "0", "", ""),
        listOf("P9", "孤儿站台", "31.207", "121.407", "0", "MISSING", "", "", "", "", "", "", "", "0", "", ""),
    )

    private val pathwaysHeader = listOf(
        "pathway_id", "from_stop_id", "to_stop_id", "pathway_mode", "is_bidirectional", "length",
        "traversal_time", "stair_count", "max_slope", "min_width", "signposted_as", "reversed_signposted_as",
    )

    /** P1 站台↔站台步道；P2 车站→出入口电梯；P3 站台→上客点楼梯；P4 坏行(空 id)跳过。 */
    val PATHWAYS: String = csv(
        pathwaysHeader,
        listOf("P1", "S1", "S3", "1", "1", "50.5", "30", "", "", "1.5", "往3号站台", "往1号站台"),
        listOf("P2", "S0", "E1", "5", "1", "", "60", "", "", "2.0", "北出入口", ""),
        listOf("P3", "S2", "S5", "2", "0", "", "45", "12", "", "1.2", "", ""),
        listOf("", "S1", "S2", "1", "0", "", "", "", "", "", "", ""),
    )

    private val levelsHeader = listOf("level_id", "level_index", "level_name")

    val LEVELS: String = csv(
        levelsHeader,
        listOf("L0", "0", "地面层"),
        listOf("L1", "-1", "地下一层"),
        listOf("L2", "-2", "地下二层"),
        listOf("", "9", "无效层"),
    )

    fun bytes(parentStation: Boolean = true): ByteArray = SnapshotZip.miniBytes(
        overrides = if (parentStation) mapOf("stops.txt" to STOPS) else emptyMap(),
        extra = if (parentStation) mapOf("pathways.txt" to PATHWAYS, "levels.txt" to LEVELS) else emptyMap(),
    )

    fun zip(parentStation: Boolean = true): ZipFile = SnapshotZip.mini(
        overrides = if (parentStation) mapOf("stops.txt" to STOPS) else emptyMap(),
        extra = if (parentStation) mapOf("pathways.txt" to PATHWAYS, "levels.txt" to LEVELS) else emptyMap(),
    )

    fun index(parentStation: Boolean = true): GtfsStaticIndex {
        val result = GtfsIngestor().ingest(zip(parentStation))
        check(result is TransitOutcome.Ok) { "层级测试包摄入失败: $result" }
        return result.value
    }
}
