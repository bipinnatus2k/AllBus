package io.allbus.feature.home

import androidx.annotation.StringRes

/**
 * 面板详情页的面板标识:标题/空态同源。
 * 首页已改为「出行/附近」双面板(工单 06),历史面板不再出现在首页(Q-d),
 * [HomePanel.HISTORY] 仅供「我的」页入口进入的历史详情页使用。
 */
enum class HomePanel { HISTORY, FAVORITES, NEARBY }

@get:StringRes
val HomePanel.titleRes: Int
    get() = when (this) {
        HomePanel.HISTORY -> R.string.home_tab_history
        HomePanel.FAVORITES -> R.string.home_tab_favorites
        HomePanel.NEARBY -> R.string.home_tab_nearby_detail
    }

@get:StringRes
val HomePanel.emptyRes: Int
    get() = when (this) {
        HomePanel.HISTORY -> R.string.home_empty_history
        HomePanel.FAVORITES -> R.string.home_empty_favorites
        HomePanel.NEARBY -> R.string.home_nearby_empty
    }

/** 每面板预览条数(独立于详情分页宽度 [DETAIL_PAGE_SIZE]:预览首屏 5 条即可撑起过渡)。 */
const val HOME_PREVIEW_LIMIT = 5

/** 三张详情屏统一分页页宽:碎页会放大页加载与行池建流次数。 */
const val DETAIL_PAGE_SIZE = 10
