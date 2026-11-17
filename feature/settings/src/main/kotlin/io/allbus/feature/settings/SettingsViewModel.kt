package io.allbus.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.backend.BackendState
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val backends: List<BackendState> = emptyList(),
    val activeId: String? = null,
    val alertRules: List<AlertRuleEntity> = emptyList(),
)

/** 设置 + 后端管理 + 到站提醒规则(docs/architecture.md §10/§12)。 */
class SettingsViewModel(
    private val client: TransitClient,
    private val alertRuleDao: AlertRuleDao,
    private val onActivate: suspend (String) -> Unit,
) : ViewModel() {

    private val backends = MutableStateFlow(Pair<List<BackendState>, String?>(emptyList(), null))

    val uiState: StateFlow<SettingsUiState> = combine(backends, alertRuleDao.all()) { (states, activeId), rules ->
        SettingsUiState(backends = states, activeId = activeId, alertRules = rules)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            backends.value = client.backendStates() to client.activeBackendId()?.raw
        }
    }

    fun activate(backendId: String) {
        viewModelScope.launch {
            onActivate(backendId)
            refresh()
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