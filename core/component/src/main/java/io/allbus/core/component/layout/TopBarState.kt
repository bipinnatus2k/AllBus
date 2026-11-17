package io.allbus.core.component.layout

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class TopBarConfig(
    val title: String = "",
    val navigationIcon: (@Composable () -> Unit)? = null,
    val actions: @Composable RowScope.() -> Unit = {},
    val visible: Boolean = true,
)

@Stable
class TopBarState {
    var config by mutableStateOf(TopBarConfig())
        private set

    fun set(config: TopBarConfig) {
        this.config = config
    }

    fun clear() {
        config = TopBarConfig()
    }
}

val LocalTopBarState = compositionLocalOf<TopBarState> { error("No TopBarState provided") }

@Composable
fun ProvideTopBarConfig(config: TopBarConfig) {
    val state = LocalTopBarState.current
    LaunchedEffect(config) {
        state.set(config)
    }
}
