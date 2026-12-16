package io.allbus.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.FavoriteRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * 「我的」页状态:统计卡两列(关注线路/关注站点)与「我的关注」行右侧的线路数文案数据。
 * 设计稿第三列「出行次数」按方案 §3.3 S1 删除,数据层也没有统计模型。
 */
data class ProfileUiState(
    val favoriteRouteCount: Int = 0,
    val favoriteStopCount: Int = 0,
)

/** 「我的」页 ViewModel:从 [FavoriteRepository] 的收藏流按类型计数。 */
class ProfileViewModel(
    favorites: FavoriteRepository,
) : ViewModel() {

    val uiState: StateFlow<ProfileUiState> =
        favorites.allFavorites()
            .map { entries ->
                ProfileUiState(
                    favoriteRouteCount = entries.count { it.type == FavoriteKind.ROUTE },
                    favoriteStopCount = entries.count { it.type == FavoriteKind.STOP },
                )
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileUiState())
}
