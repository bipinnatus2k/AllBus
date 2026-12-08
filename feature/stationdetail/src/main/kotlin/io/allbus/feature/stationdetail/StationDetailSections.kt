package io.allbus.feature.stationdetail

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.semantic.StopBadgeSpec
import io.allbus.core.designsystem.semantic.StopBadges
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Pathway
import io.allbus.core.model.PathwayMode
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StationLevel
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.WheelchairAccessibility
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/**
 * 站点层级区块:车站头 + 站台分组 + 出入口 + 楼层 + 站内路径。
 * 每个区块仅在数据存在时渲染([StationSectionModel.isEmpty] 整块消失);
 * 扁平 feed 的 StationInfo 只有自身 → 本组件不产生任何可见内容。
 */
@Composable
internal fun StationSectionsBlock(
    sections: StationSectionModel,
    modifier: Modifier = Modifier,
) {
    if (sections.isEmpty) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("station/sections"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        sections.header?.let { StationHeader(it) }
        if (sections.platforms.isNotEmpty()) {
            MochiListSection(header = stringResource(R.string.station_section_platforms)) {
                sections.platforms.forEach { platform -> PlatformRow(platform) }
            }
        }
        if (sections.entrances.isNotEmpty()) {
            MochiListSection(header = stringResource(R.string.station_section_entrances)) {
                sections.entrances.forEach { entrance -> EntranceRow(entrance) }
            }
        }
        if (sections.levels.isNotEmpty()) {
            MochiListSection(header = stringResource(R.string.station_section_levels)) {
                sections.levels.forEach { level -> LevelRow(level) }
            }
        }
        if (sections.pathways.isNotEmpty()) {
            MochiListSection(header = stringResource(R.string.station_section_pathways)) {
                sections.pathways.forEach { pathway -> PathwayRow(pathway) }
            }
        }
    }
}

@Composable
private fun StationHeader(header: StationHeaderModel) {
    val station = header.station
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("station/header"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = station.name,
                style = MochiTheme.textStyles.titleLarge,
                modifier = Modifier.weight(1f),
            )
            StopBadges(station)
        }
        if (header.platformCount > 0) {
            Text(
                text = stringResource(R.string.station_platform_count, header.platformCount),
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlatformRow(platform: PlatformModel) {
    val stop = platform.stop
    MochiListRow(
        title = stop.name,
        subtitle = platform.lines.joinToString(" · ").takeIf { it.isNotBlank() },
        leading = { MochiIonicon(name = "location") },
        status = { StopBadges(stop) },
        modifier = Modifier.testTag("station/platform/${stop.id.raw}"),
    )
}

@Composable
private fun EntranceRow(entrance: StopSummary) {
    MochiListRow(
        title = entrance.name,
        leading = { MochiIonicon(name = "enter-outline") },
        status = { StopBadges(entrance) },
        modifier = Modifier.testTag("station/entrance/${entrance.id.raw}"),
    )
}

@Composable
private fun LevelRow(level: StationLevel) {
    val label = level.name ?: level.index?.let { stringResource(R.string.station_level_index, formatIndex(it)) }
        ?: level.id
    MochiListRow(
        title = label,
        subtitle = level.index?.takeIf { level.name != null }
            ?.let { stringResource(R.string.station_level_index, formatIndex(it)) },
        leading = { MochiIonicon(name = "layers") },
        modifier = Modifier.testTag("station/level/${level.id}"),
    )
}

@Composable
private fun PathwayRow(model: PathwayModel) {
    val pathway = model.pathway
    val mode = stringResource(pathway.mode.titleRes)
    val minutes = pathway.traversalTimeSeconds?.let {
        stringResource(R.string.station_pathway_minutes, (it + 59) / 60)
    }
    val subtitle = listOfNotNull(mode, minutes).joinToString(" · ")
    MochiListRow(
        title = "${model.fromName} → ${model.toName}",
        subtitle = subtitle,
        leading = { MochiIonicon(name = "swap-horizontal") },
        status = {
            // 只有电梯是 GTFS 可判定的无障碍路径;楼梯/扶梯不臆造「可无障碍」
            if (pathway.mode == PathwayMode.ELEVATOR) {
                StopBadges(listOf(StopBadgeSpec.Wheelchair(accessible = true)))
            }
        },
        modifier = Modifier.testTag("station/pathway/${pathway.id}"),
    )
}

@get:StringRes
private val PathwayMode.titleRes: Int
    get() = when (this) {
        PathwayMode.WALKWAY -> R.string.station_pathway_mode_walkway
        PathwayMode.STAIRS -> R.string.station_pathway_mode_stairs
        PathwayMode.MOVING_SIDEWALK -> R.string.station_pathway_mode_moving_sidewalk
        PathwayMode.ESCALATOR -> R.string.station_pathway_mode_escalator
        PathwayMode.ELEVATOR -> R.string.station_pathway_mode_elevator
        PathwayMode.FARE_GATE -> R.string.station_pathway_mode_fare_gate
        PathwayMode.EXIT_GATE -> R.string.station_pathway_mode_exit_gate
        PathwayMode.UNKNOWN -> R.string.station_pathway_mode_unknown
    }

/** -1.0 → "-1";-1.5 → "-1.5";空 index 由调用方处理。 */
private fun formatIndex(index: Double): String =
    if (index == index.toLong().toDouble()) index.toLong().toString() else index.toString()

// region Preview

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StationSectionsBlockPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background)) {
            StationSectionsBlock(
                sections = stationSections(
                    StationInfo(
                        station = StopSummary(
                            id = StopId("S0"),
                            name = "枢纽中心",
                            locationType = io.allbus.core.model.StopLocationType.STATION,
                            stopCode = "0001",
                            wheelchairBoarding = WheelchairAccessibility.ACCESSIBLE,
                        ),
                        platforms = listOf(
                            StopSummary(
                                id = StopId("S1"),
                                name = "东广场",
                                parentStationId = StopId("S0"),
                                platformCode = "A",
                                stopCode = "1001",
                                wheelchairBoarding = WheelchairAccessibility.ACCESSIBLE,
                            ),
                            StopSummary(
                                id = StopId("S2"),
                                name = "市政府",
                                parentStationId = StopId("S0"),
                                platformCode = "B",
                                wheelchairBoarding = WheelchairAccessibility.NOT_ACCESSIBLE,
                            ),
                        ),
                        entrances = listOf(
                            StopSummary(
                                id = StopId("E1"),
                                name = "北出入口",
                                locationType = io.allbus.core.model.StopLocationType.ENTRANCE,
                                wheelchairBoarding = WheelchairAccessibility.ACCESSIBLE,
                            ),
                        ),
                        pathways = listOf(
                            Pathway(
                                id = "P1",
                                fromStopId = StopId("S1"),
                                toStopId = StopId("S2"),
                                mode = PathwayMode.WALKWAY,
                                traversalTimeSeconds = 90,
                            ),
                            Pathway(
                                id = "P2",
                                fromStopId = StopId("S0"),
                                toStopId = StopId("E1"),
                                mode = PathwayMode.ELEVATOR,
                                traversalTimeSeconds = 60,
                            ),
                        ),
                        levels = listOf(
                            StationLevel(id = "L0", index = 0.0, name = "地面层"),
                            StationLevel(id = "L1", index = -1.0, name = "地下一层"),
                        ),
                    ),
                ),
            )
        }
    }
}

// endregion
