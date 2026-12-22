package io.allbus.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import io.allbus.core.alerting.AlertRule
import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendPreparation
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CITY_AUTO
import io.allbus.core.backend.CoverageSource
import io.allbus.core.backend.SettingKind
import io.allbus.core.backend.SettingSpec
import io.allbus.core.data.CityDirectory
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.model.CityInfo
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.theme.MochiTheme

private val PaneItemSpacing = 12.dp
private val PaneContentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 88.dp)
private val CardTextPadding = PaddingValues(horizontal = MochiListDefaults.RowPadding, vertical = 8.dp)

/** 后端子页数据(与操作回调分开,避免面板与卡片参数膨胀)。 */
private data class BackendsPaneState(
    val backends: List<BackendState>,
    val activeId: String?,
    val configs: Map<String, Map<String, String>>,
    val cityDirectories: Map<String, CityDirectory>,
    val autoCities: Map<String, String>,
)

private data class BackendCardData(
    val item: BackendState,
    val active: Boolean,
    val configValues: Map<String, String>,
    val cityDirectory: CityDirectory?,
    val autoCityId: String?,
)

private class BackendCardActions(
    val onConfigValueChange: (String, String) -> Unit,
    val onActivate: () -> Unit,
    val onSaveConfig: (BackendManifest, Map<String, String>) -> Unit,
    val onRetry: () -> Unit,
)

@Composable
internal fun BackendsPane(
    backends: List<BackendState>,
    activeId: String?,
    configs: Map<String, Map<String, String>>,
    cityDirectories: Map<String, CityDirectory>,
    autoCities: Map<String, String>,
    onActivate: (String) -> Unit,
    onSaveConfig: (BackendManifest, Map<String, String>) -> Unit,
    onRetry: () -> Unit,
) {
    // 配置草稿提升到面板级:卡片滚出视口或被重组时不再丢未保存输入。
    val drafts = remember { mutableStateMapOf<String, Map<String, String>>() }
    val state = BackendsPaneState(backends, activeId, configs, cityDirectories, autoCities)
    CompositionLocalProvider(LocalMochiListItemSpacing provides PaneItemSpacing) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaneContentPadding,
            verticalArrangement = Arrangement.spacedBy(PaneItemSpacing),
        ) {
            items(
                items = state.backends,
                key = { item ->
                    when (item) {
                        is BackendState.Active -> "active:${item.manifest.id.raw}"
                        is BackendState.Disabled -> "disabled:${item.id.raw}"
                    }
                },
                contentType = { "backend" },
            ) { item ->
                val backendId = (item as? BackendState.Active)?.manifest?.id?.raw
                val values = backendId?.let { drafts[it] } ?: backendId?.let { state.configs[it] }.orEmpty()
                BackendCard(
                    data = BackendCardData(
                        item = item,
                        active = item is BackendState.Active && item.manifest.id.raw == state.activeId,
                        configValues = values,
                        cityDirectory = backendId?.let { state.cityDirectories[it] },
                        autoCityId = backendId?.let { state.autoCities[it] },
                    ),
                    actions = BackendCardActions(
                        onConfigValueChange = { key, value ->
                            if (backendId != null) drafts[backendId] = values + (key to value)
                        },
                        onActivate = { if (item is BackendState.Active) onActivate(item.manifest.id.raw) },
                        onSaveConfig = onSaveConfig,
                        onRetry = onRetry,
                    ),
                )
            }
        }
    }
}

@Composable
internal fun PluginsPane(
    pluginToggles: List<PluginToggle>,
    onEnabledChange: (String, Boolean) -> Unit,
    onInstallClick: () -> Unit,
) {
    CompositionLocalProvider(LocalMochiListItemSpacing provides PaneItemSpacing) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaneContentPadding,
            verticalArrangement = Arrangement.spacedBy(PaneItemSpacing),
        ) {
            mochiListSection(key = "plugins") {
                rows(
                    items = pluginToggles,
                    key = { "plugin:${it.id}" },
                    contentType = { "plugin" },
                ) { toggle ->
                    val cd = stringResource(R.string.settings_plugin_toggle, toggle.id)
                    MochiListRow(
                        title = toggle.id,
                        trailing = {
                            MochiSwitch(
                                checked = toggle.enabled,
                                onCheckedChange = { enabled -> onEnabledChange(toggle.id, enabled) },
                                modifier = Modifier
                                    .testTag("settings/plugin-toggle")
                                    .semantics { contentDescription = cd },
                            )
                        },
                    )
                }
            }
            item(key = "install") {
                MochiButton(
                    onClick = onInstallClick,
                    modifier = Modifier.padding(top = 4.dp).testTag("settings/install-plugin"),
                ) {
                    Text(stringResource(R.string.settings_install_plugin))
                }
            }
        }
    }
}

@Composable
internal fun AlertsPane(
    rules: List<AlertRule>,
    onAdd: (String, String?, Int) -> Unit,
    onEnabledChange: (AlertRule, Boolean) -> Unit,
    onDelete: (AlertRule) -> Unit,
) {
    // 编辑器输入提升到面板级:滚出视口不丢草稿。
    var stopId by remember { mutableStateOf("") }
    var routeId by remember { mutableStateOf("") }
    var lead by remember { mutableStateOf("5") }
    CompositionLocalProvider(LocalMochiListItemSpacing provides PaneItemSpacing) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaneContentPadding,
            verticalArrangement = Arrangement.spacedBy(PaneItemSpacing),
        ) {
            item(key = "alert-editor") {
                MochiListCard(Modifier.fillMaxWidth()) {
                    MochiListTextFieldRow(
                        value = stopId,
                        onValueChange = { stopId = it },
                        label = stringResource(R.string.settings_alert_stop),
                        modifier = Modifier.testTag("settings/alert-stop"),
                    )
                    MochiListTextFieldRow(
                        value = routeId,
                        onValueChange = { routeId = it },
                        label = stringResource(R.string.settings_alert_route),
                    )
                    MochiListTextFieldRow(
                        value = lead,
                        onValueChange = { lead = it.filter(Char::isDigit) },
                        label = stringResource(R.string.settings_alert_lead),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    MochiButton(
                        onClick = {
                            onAdd(stopId, routeId.ifBlank { null }, lead.toIntOrNull() ?: 0)
                            stopId = ""
                            routeId = ""
                        },
                        enabled = stopId.isNotBlank() && (lead.toIntOrNull() ?: 0) > 0,
                        modifier = Modifier
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
                            .testTag("settings/alert-add"),
                    ) {
                        Text(stringResource(R.string.settings_alert_add))
                    }
                }
            }
            mochiListSection(key = "rules") {
                rows(
                    items = rules,
                    key = { it.id },
                    contentType = { "alert-rule" },
                ) { rule ->
                    val toggleCd = stringResource(R.string.settings_alert_toggle, rule.stopId)
                    MochiListRow(
                        title = stringResource(R.string.settings_alert_rule, rule.stopId, rule.leadMinutes),
                        subtitle = rule.routeId,
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MochiSwitch(
                                    checked = rule.enabled,
                                    onCheckedChange = { enabled -> onEnabledChange(rule, enabled) },
                                    modifier = Modifier.semantics { contentDescription = toggleCd },
                                )
                                MochiButton(
                                    onClick = { onDelete(rule) },
                                    style = MochiButtonStyle.Text,
                                ) {
                                    Text(stringResource(R.string.settings_alert_delete))
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BackendCard(
    data: BackendCardData,
    actions: BackendCardActions,
) {
    MochiListCard(Modifier.fillMaxWidth()) {
        when (val item = data.item) {
            is BackendState.Active -> {
                MochiListRow(
                    title = item.manifest.name,
                    subtitle = "${item.manifest.id.raw} · v${item.manifest.version} · engine=${item.manifest.engine.name.lowercase()}",
                    trailing = {
                        MochiChip(
                            label = if (data.active) {
                                stringResource(R.string.settings_active)
                            } else {
                                stringResource(R.string.settings_activate)
                            },
                            selected = data.active,
                            onClick = actions.onActivate,
                        )
                    },
                )
                MochiListRow(
                    title = stringResource(R.string.settings_capabilities),
                    subtitle = item.granted.joinToString(", ") { it.wireName },
                )
                MochiListRow(
                    title = stringResource(R.string.settings_coverage),
                    subtitle = coverageText(item.coverage),
                )
                if (item.manifest.netAllowlist.isNotEmpty()) {
                    MochiListRow(
                        title = stringResource(R.string.settings_net_allowlist),
                        subtitle = item.manifest.netAllowlist.joinToString(", "),
                    )
                }
                BackendPreparationRow(
                    preparation = item.preparation,
                    onRetry = actions.onRetry,
                )
                if (item.manifest.settings.isNotEmpty()) {
                    Text(
                        stringResource(R.string.settings_config_title),
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(CardTextPadding),
                    )
                    item.manifest.settings.fastForEach { spec ->
                        SettingField(
                            spec = spec,
                            value = data.configValues[spec.key] ?: spec.default.orEmpty(),
                            cityDirectory = data.cityDirectory
                                ?.takeIf { spec.key == item.manifest.cityParam },
                            autoCityId = data.autoCityId
                                ?.takeIf { spec.key == item.manifest.cityParam },
                            onValueChange = { value -> actions.onConfigValueChange(spec.key, value) },
                        )
                    }
                    MochiButton(
                        onClick = { actions.onSaveConfig(item.manifest, data.configValues) },
                        modifier = Modifier
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
                            .testTag("settings/config-save"),
                    ) {
                        Text(stringResource(R.string.settings_save_config))
                    }
                }
            }

            is BackendState.Disabled -> {
                MochiListRow(title = item.id.raw)
                Text(
                    stringResource(R.string.settings_backend_disabled) + ": " + item.reason,
                    style = MochiTheme.textStyles.subhead,
                    color = MochiTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(CardTextPadding),
                )
            }
        }
    }
}

@Composable
private fun BackendPreparationRow(
    preparation: BackendPreparation?,
    onRetry: () -> Unit,
) {
    preparation ?: return
    val label = when (preparation) {
        is BackendPreparation.Downloading ->
            stringResource(
                R.string.settings_prep_downloading,
                formatBytes(preparation.bytesSoFar) +
                    (preparation.bytesTotal?.let { " / ${formatBytes(it)}" } ?: ""),
            )
        is BackendPreparation.Parsing -> stringResource(R.string.settings_prep_parsing, preparation.phase)
        is BackendPreparation.Ready -> preparation.stats
        is BackendPreparation.Refreshing -> stringResource(R.string.settings_prep_refreshing)
        is BackendPreparation.Failed -> stringResource(R.string.settings_prep_failed, preparation.reason)
    }
    Text(
        label,
        style = MochiTheme.textStyles.subhead,
        color = if (preparation is BackendPreparation.Failed) {
            MochiTheme.colorScheme.error
        } else {
            MochiTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.fillMaxWidth().padding(CardTextPadding),
    )
    if (preparation is BackendPreparation.Failed && preparation.retryable) {
        MochiListButton(
            text = stringResource(R.string.settings_prep_retry),
            onClick = onRetry,
        )
    }
}

@Composable
private fun SettingField(
    spec: SettingSpec,
    value: String,
    cityDirectory: CityDirectory?,
    autoCityId: String?,
    onValueChange: (String) -> Unit,
) {
    if (cityDirectory is CityDirectory.Ready && cityDirectory.cities.isNotEmpty()) {
        CitySelector(
            title = spec.title,
            cities = cityDirectory.cities,
            selected = value,
            stale = cityDirectory.stale,
            autoCityId = autoCityId,
            onSelect = onValueChange,
        )
        return
    }
    when (spec.kind) {
        SettingKind.TOGGLE -> MochiListRow(
            title = spec.title,
            trailing = {
                MochiSwitch(
                    checked = value.toBoolean(),
                    onCheckedChange = { onValueChange(it.toString()) },
                )
            },
        )

        SettingKind.SECRET, SettingKind.PASSWORD -> MochiListTextFieldRow(
            value = value,
            onValueChange = onValueChange,
            label = spec.title,
            secure = true,
        )

        SettingKind.ENDPOINT, SettingKind.TEXT -> MochiListTextFieldRow(
            value = value,
            onValueChange = onValueChange,
            label = spec.title + if (spec.required) " *" else "",
            keyboardOptions = if (spec.kind == SettingKind.ENDPOINT) {
                KeyboardOptions(keyboardType = KeyboardType.Uri)
            } else {
                KeyboardOptions.Default
            },
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}

/**
 * 城市选择器(docs/multi-backend.md §6.1/§7.2):可搜索的弹层列表 + 「自动」项。
 * 存值仍是该后端自己的城市 id;「自动」写入 [CITY_AUTO] 哨兵,由宿主物化 site 时解析。
 */
@Composable
private fun CitySelector(
    title: String,
    cities: List<CityInfo>,
    selected: String,
    stale: Boolean,
    autoCityId: String?,
    onSelect: (String) -> Unit,
) {
    val sheetState = rememberShownMochiSheetState()
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val selectedCity = cities.firstOrNull { it.id == selected }
    val isAuto = selected.isBlank() || selected == CITY_AUTO
    val autoCity = autoCityId?.let { id -> cities.firstOrNull { it.id == id } }
    val label = when {
        isAuto -> autoCity?.let { stringResource(R.string.settings_city_auto_resolved, cityLabel(it)) }
            ?: stringResource(R.string.settings_city_auto)
        selectedCity != null -> cityLabel(selectedCity)
        else -> selected
    }

    MochiListRow(
        title = title,
        subtitle = stringResource(if (stale) R.string.settings_city_stale else R.string.settings_city_subtitle, label),
        trailing = {
            MochiChip(
                label = stringResource(R.string.settings_city_change),
                selected = false,
                onClick = {
                    query = ""
                    open = true
                },
            )
        },
    )

    if (!open) return
    MochiSheet(state = sheetState, onDismiss = { open = false }) {
        MochiSheetContent {
            CitySelectorSheetContent(
                state = CitySelectorSheetState(
                    query = query,
                    stale = stale,
                    autoCity = autoCity,
                    currentLabel = label,
                    isAuto = isAuto,
                    selected = selected,
                    cities = cities,
                ),
                actions = CitySelectorSheetActions(
                    onQueryChange = { query = it },
                    onSelect = { id ->
                        onSelect(id)
                        open = false
                    },
                ),
            )
        }
    }
}

private class CitySelectorSheetState(
    val query: String,
    val stale: Boolean,
    val autoCity: CityInfo?,
    val currentLabel: String,
    val isAuto: Boolean,
    val selected: String,
    val cities: List<CityInfo>,
)

private class CitySelectorSheetActions(
    val onQueryChange: (String) -> Unit,
    val onSelect: (String) -> Unit,
)

@Composable
private fun CitySelectorSheetContent(
    state: CitySelectorSheetState,
    actions: CitySelectorSheetActions,
) {
    val filtered = filteredCities(state.cities, state.query)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MochiSearchBar(
            query = state.query,
            onQueryChange = actions.onQueryChange,
            placeholder = stringResource(R.string.settings_city_search),
            modifier = Modifier.testTag("settings/city/search"),
        )
        if (state.query.isBlank()) {
            MochiListCard(Modifier.fillMaxWidth()) {
                MochiListRow(
                    title = stringResource(R.string.settings_city_current_location),
                    subtitle = cityCurrentSubtitle(state.stale, state.autoCity, state.currentLabel),
                    checked = state.isAuto,
                    onClick = { actions.onSelect(CITY_AUTO) },
                    modifier = Modifier.testTag("settings/city/auto"),
                )
            }
            CitySection(
                header = stringResource(R.string.settings_city_hot),
                cities = state.cities.take(HOT_CITY_COUNT),
                selected = state.selected,
                onSelect = { city -> actions.onSelect(city.id) },
            )
            CitySection(
                header = stringResource(R.string.settings_city_more),
                cities = state.cities.drop(HOT_CITY_COUNT),
                selected = state.selected,
                onSelect = { city -> actions.onSelect(city.id) },
            )
        } else if (filtered.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_city_no_result),
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            )
        } else {
            CitySection(
                header = stringResource(R.string.settings_city_search_results),
                cities = filtered,
                selected = state.selected,
                onSelect = { city -> actions.onSelect(city.id) },
            )
        }
    }
}

private const val HOT_CITY_COUNT = 4

private fun filteredCities(cities: List<CityInfo>, query: String): List<CityInfo> {
    val q = query.trim()
    if (q.isEmpty()) return cities
    return cities.filter { it.name.contains(q, ignoreCase = true) || it.region?.contains(q, ignoreCase = true) == true }
}

@Composable
private fun cityCurrentSubtitle(stale: Boolean, autoCity: CityInfo?, label: String): String = when {
    stale -> stringResource(R.string.settings_city_stale, label)
    autoCity != null -> stringResource(R.string.settings_city_auto_resolved, cityLabel(autoCity))
    else -> stringResource(R.string.settings_city_auto_hint)
}

/** 半屏内的城市分组:标题 + 一张列表卡;无城市时不渲染。 */
@Composable
private fun CitySection(
    header: String,
    cities: List<CityInfo>,
    selected: String,
    onSelect: (CityInfo) -> Unit,
) {
    if (cities.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = header,
            style = MochiTheme.textStyles.navTitle,
            color = MochiTheme.colorScheme.onSurface,
        )
        MochiListCard(Modifier.fillMaxWidth()) {
            cities.forEach { city ->
                MochiListRow(
                    title = cityLabel(city),
                    subtitle = if (city.center == null) {
                        stringResource(R.string.settings_city_no_center)
                    } else {
                        null
                    },
                    checked = city.id == selected,
                    onClick = { onSelect(city) },
                    modifier = Modifier.testTag("settings/city/${city.id}"),
                )
            }
        }
    }
}

/** 「上海 · 上海市」;区划与名字重复(直辖市的 name==region)时不重复显示。 */
@Composable
internal fun cityLabel(city: CityInfo): String =
    city.region?.takeIf { it.isNotBlank() && it != city.name }?.let { "${city.name} · $it" } ?: city.name

/** 覆盖范围文案(docs/multi-backend.md §8):范围 + 来源。 */
@Composable
private fun coverageText(coverage: BackendCoverage?): String {
    val bounds = coverage?.bounds
        ?: return stringResource(R.string.settings_coverage_unknown)
    val area = stringResource(
        R.string.settings_coverage_area,
        "%.2f".format(bounds.minLon),
        "%.2f".format(bounds.minLat),
        "%.2f".format(bounds.maxLon),
        "%.2f".format(bounds.maxLat),
    )
    return when (coverage.source) {
        CoverageSource.DECLARED -> stringResource(R.string.settings_coverage_declared, area)
        CoverageSource.DERIVED -> stringResource(R.string.settings_coverage_derived, area)
        CoverageSource.CITY_CENTER -> stringResource(R.string.settings_coverage_city_center, area)
        CoverageSource.PROBED -> stringResource(R.string.settings_coverage_probed, area)
        CoverageSource.UNKNOWN -> stringResource(R.string.settings_coverage_unknown)
    }
}
