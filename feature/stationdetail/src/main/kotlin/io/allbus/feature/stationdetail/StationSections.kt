package io.allbus.feature.stationdetail

import io.allbus.core.model.Pathway
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StationLevel
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.WheelchairAccessibility

/**
 * 站内区块的纯映射(可 JVM 直测,业务规则不埋在 Composable 里):
 * - 站台按 id 去重(不重复列出同一站台);
 * - 站台行携带线路 id(后端无线路信息 → 空,不显示占位);
 * - 路径端点名称从车站/站台/出入口名称表解析,缺失回退原始 id;
 * - 层级按 index 升序(null 最后)。
 * 全部为空 → [StationSectionModel.EMPTY],界面不渲染任何区块(扁平 feed 与旧行为一致)。
 */
internal data class StationSectionModel(
    val header: StationHeaderModel? = null,
    val platforms: List<PlatformModel> = emptyList(),
    val entrances: List<StopSummary> = emptyList(),
    val levels: List<StationLevel> = emptyList(),
    val pathways: List<PathwayModel> = emptyList(),
) {
    val isEmpty: Boolean
        get() = header == null && platforms.isEmpty() && entrances.isEmpty() &&
            levels.isEmpty() && pathways.isEmpty()

    companion object {
        val EMPTY = StationSectionModel()
    }
}

internal data class StationHeaderModel(
    val station: StopSummary,
    val platformCount: Int,
)

internal data class PlatformModel(
    val stop: StopSummary,
    val lines: List<String>,
)

internal data class PathwayModel(
    val pathway: Pathway,
    val fromName: String,
    val toName: String,
)

internal fun stationSections(info: StationInfo?): StationSectionModel {
    if (info == null) return StationSectionModel.EMPTY
    val station = info.station
    val platforms = info.platforms
        .distinctBy { it.id }
        .filter { it.id != station.id }
        .map { stop -> PlatformModel(stop = stop, lines = stop.routeIds.map { it.raw }.distinct()) }
    val platformIds = platforms.mapTo(HashSet()) { it.stop.id }
    val entrances = info.entrances
        .distinctBy { it.id }
        .filter { it.id != station.id && it.id !in platformIds }
    val pathways = info.pathways.distinctBy { it.id }
    val levels = info.levels
        .distinctBy { it.id }
        .sortedWith(compareBy(nullsLast<Double>()) { it.index })
    val hasHeader = platforms.isNotEmpty() || entrances.isNotEmpty() || pathways.isNotEmpty() ||
        levels.isNotEmpty() || station.stopCode != null || station.platformCode != null ||
        station.wheelchairBoarding != WheelchairAccessibility.UNKNOWN
    if (!hasHeader) return StationSectionModel.EMPTY

    val names = HashMap<StopId, String>(platforms.size + entrances.size + 1)
    names[station.id] = station.name
    platforms.forEach { names[it.stop.id] = it.stop.name }
    entrances.forEach { names[it.id] = it.name }
    return StationSectionModel(
        header = StationHeaderModel(
            station = station,
            platformCount = platforms.size,
        ),
        platforms = platforms,
        entrances = entrances,
        levels = levels,
        pathways = pathways.map { pathway ->
            PathwayModel(
                pathway = pathway,
                fromName = names[pathway.fromStopId] ?: pathway.fromStopId.raw,
                toName = names[pathway.toStopId] ?: pathway.toStopId.raw,
            )
        },
    )
}
