package io.allbus.feature.home

import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.HistoryEntry

/**
 * 主页面板预览快照:三张详情页的过渡首帧种子。
 * 主页 VM 每次状态发射时记录;详情 VM 构造时读取 —— 分页未就绪前先渲染与主页同源同布局的条目,
 * 分页就绪后按 key 对齐插值/删除([pagedRows])。进程重启后为空,详情页自然回退到分页骨架。
 */
class HomePanelPreview {
    var history: List<HistoryEntry> = emptyList()
        private set
    var favorites: List<FavoriteEntry> = emptyList()
        private set
    var nearby: List<NearbyStop> = emptyList()
        private set

    /** 主页每次状态发射写入一次(WhileSubscribed 门控:主页不可见时保留最后一次快照)。 */
    fun record(state: HomeUiState) {
        history = state.history
        favorites = state.favorites
        nearby = state.nearby
    }
}
