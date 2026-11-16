package io.allbus.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.backend.BackendState
import io.allbus.core.data.TransitClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class SettingsUiState(
    val backends: List<BackendState> = emptyList(),
    val activeId: String? = null,
)

/** 设置 + 后端管理(docs/architecture.md §12)。 */
class SettingsViewModel(
    private val client: TransitClient,
    private val onActivate: suspend (String) -> Unit,
) : ViewModel() {

    private val state = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val states = client.backendStates()
            state.value = SettingsUiState(
                backends = states,
                activeId = client.activeBackendId()?.raw,
            )
        }
    }

    fun activate(backendId: String) {
        viewModelScope.launch {
            onActivate(backendId)
            refresh()
        }
    }
}
