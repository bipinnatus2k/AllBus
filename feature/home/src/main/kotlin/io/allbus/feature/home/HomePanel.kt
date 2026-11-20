package io.allbus.feature.home

import androidx.annotation.StringRes

/** 主页三个面板:预览面板与对应详情页共用(标题/空态/共享 key 同源)。 */
enum class HomePanel { HISTORY, FAVORITES, NEARBY }

@get:StringRes
val HomePanel.titleRes: Int
    get() = when (this) {
        HomePanel.HISTORY -> R.string.home_tab_history
        HomePanel.FAVORITES -> R.string.home_tab_favorites
        HomePanel.NEARBY -> R.string.home_tab_nearby
    }

@get:StringRes
val HomePanel.emptyRes: Int
    get() = when (this) {
        HomePanel.HISTORY -> R.string.home_empty_history
        HomePanel.FAVORITES -> R.string.home_empty_favorites
        HomePanel.NEARBY -> R.string.home_nearby_empty
    }

/** 标题共享 key:主页 panel 标题 ↔ 详情页顶栏标题(docs/architecture.md §12)。 */
val HomePanel.titleKey: String get() = "panel-title-${name.lowercase()}"

/** 面板固定顺序:附近 → 收藏 → 历史(沿用旧主页业务顺序)。 */
val homePanelOrder: List<HomePanel> = listOf(HomePanel.NEARBY, HomePanel.FAVORITES, HomePanel.HISTORY)

/** 每面板预览条数(与详情分页 PAGE_SIZE 对齐,保证首屏条目一一对应)。 */
const val HOME_PREVIEW_LIMIT = 5
