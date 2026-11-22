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

/** 内容容器共享 key:主页 panel 内容列 ↔ 详情页列表容器(整列表 sharedElement 过渡,替代逐行)。 */
val HomePanel.contentKey: String get() = "panel-content-${name.lowercase()}"

/** 面板固定顺序:附近 → 收藏 → 历史(沿用旧主页业务顺序)。 */
val homePanelOrder: List<HomePanel> = listOf(HomePanel.NEARBY, HomePanel.FAVORITES, HomePanel.HISTORY)

/** 每面板预览条数(独立于详情分页宽度 [DETAIL_PAGE_SIZE]:预览首屏 5 条即可撑起过渡)。 */
const val HOME_PREVIEW_LIMIT = 5

/** 三张详情屏统一分页页宽:碎页会放大页加载与行池建流次数。 */
const val DETAIL_PAGE_SIZE = 10
