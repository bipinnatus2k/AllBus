package io.allbus.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.SettingKind
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PluginToggle(val id: String, val enabled: Boolean)

sealed interface SettingsEvent {
    data class PluginInstalled(val id: String) : SettingsEvent
    data class PluginInstallFailed(val reason: String) : SettingsEvent
}

data class SettingsUiState(
    val backends: List<BackendState> = emptyList(),
    val activeId: String? = null,
    val alertRules: List<AlertRuleEntity> = emptyList(),
    val pluginToggles: List<PluginToggle> = emptyList(),
    /** backendId → (SettingSpec.key → 值;SECRET 也在内,UI 负责掩码显示)。 */
    val configs: Map<String, Map<String, String>> = emptyMap(),
)

private data class SettingsSnapshot(
    val backends: List<BackendState> = emptyList(),
    val activeId: String? = null,
    val pluginToggles: List<PluginToggle> = emptyList(),
    val configs: Map<String, Map<String, String>> = emptyMap(),
)

/** 设置 + 后端管理 + 插件启停/配置 + 到站提醒规则(docs/architecture.md §10/§12)。 */
class SettingsViewModel(
    private val client: TransitClient,
    private val alertRuleDao: AlertRuleDao,
    private val gateway: BackendSettingsGateway,
) : ViewModel() {

    private val snapshot = MutableStateFlow(SettingsSnapshot())
    private val event = MutableSharedFlow<SettingsEvent>(extraBufferCapacity = 1)

    val events: SharedFlow<SettingsEvent> = event

    val uiState: StateFlow<SettingsUiState> = combine(snapshot, alertRuleDao.all()) { s, rules ->
        SettingsUiState(
            backends = s.backends,
            activeId = s.activeId,
            alertRules = rules,
            pluginToggles = s.pluginToggles,
            configs = s.configs,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val states = client.backendStates()
            val activeId = client.activeBackendId()?.raw
            val toggles = gateway.bundledPluginIds().map { id ->
                PluginToggle(id = id, enabled = gateway.isPluginEnabled(id))
            }
            val configs = states.filterIsInstance<BackendState.Active>().associate { active ->
                val config = gateway.backendConfig(active.manifest)
                active.manifest.id.raw to (config.values + config.secrets + config.configSecrets)
            }
            snapshot.value = SettingsSnapshot(
                backends = states,
                activeId = activeId,
                pluginToggles = toggles,
                configs = configs,
            )
        }
    }

    fun activate(backendId: String) {
        viewModelScope.launch {
            gateway.setActiveBackendId(backendId)
            refresh()
        }
    }

    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        viewModelScope.launch {
            gateway.setPluginEnabled(pluginId, enabled)
            gateway.reloadBackends()
            refresh()
        }
    }

    /** 保存某后端的 SettingSpec 表单;空值不覆盖已存值/默认值。 */
    fun saveConfig(manifest: BackendManifest, values: Map<String, String>) {
        viewModelScope.launch {
            manifest.settings.forEach { spec ->
                // 空值 = 清除已存配置(回退 manifest 默认值)
                gateway.setBackendValue(
                    backendId = manifest.id.raw,
                    key = spec.key,
                    value = values[spec.key].orEmpty(),
                    secret = spec.kind == SettingKind.SECRET || spec.kind == SettingKind.PASSWORD,
                )
            }
            gateway.reloadBackends()
            refresh()
        }
    }

    /** 原生协议族准备失败等场景的手动重试(幂等 reload)。 */
    fun reloadBackends() {
        viewModelScope.launch {
            gateway.reloadBackends()
            refresh()
        }
    }

    /** SAF 安装 zip 插件包;成功后重载后端并刷新列表。 */
    fun installPlugin(uri: Uri) {
        viewModelScope.launch {
            val result = gateway.installPlugin(uri)
            val id = result.getOrNull()
            if (id != null) {
                gateway.reloadBackends()
                refresh()
                event.tryEmit(SettingsEvent.PluginInstalled(id))
            } else {
                event.tryEmit(
                    SettingsEvent.PluginInstallFailed(
                        result.exceptionOrNull()?.message ?: "unknown",
                    ),
                )
            }
        }
    }

    /** 新增提醒规则(站点必填;线路可空 = 该站全部线路;提前分钟数须 > 0)。 */
    fun addAlertRule(stopId: String, routeId: String?, leadMinutes: Int) {
        if (stopId.isBlank() || leadMinutes <= 0) return
        viewModelScope.launch {
            alertRuleDao.upsert(
                AlertRuleEntity(
                    stopId = stopId.trim(),
                    routeId = routeId?.trim()?.takeIf { it.isNotEmpty() },
                    leadMinutes = leadMinutes,
                    enabled = true,
                ),
            )
        }
    }

    fun setAlertEnabled(rule: AlertRuleEntity, enabled: Boolean) {
        viewModelScope.launch { alertRuleDao.upsert(rule.copy(enabled = enabled)) }
    }

    fun deleteAlertRule(rule: AlertRuleEntity) {
        viewModelScope.launch { alertRuleDao.delete(rule) }
    }
}
