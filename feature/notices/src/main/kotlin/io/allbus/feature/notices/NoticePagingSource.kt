package io.allbus.feature.notices

import androidx.paging.PagingSource
import androidx.paging.PagingState
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Notice
import io.allbus.core.model.TransitError

/** 公告分页源:client.notices(cursor, pageSize) → LoadResult(严重度筛选在数据源内完成)。 */
class NoticePagingSource(
    private val transit: TransitClient,
    private val filter: NoticeSeverityFilter = NoticeSeverityFilter.ALL,
    /** 首页(游标 0)加载后回调:VM 据此判定数据源是否提供严重度类型(chips 降级)。 */
    private val onFirstPage: (List<Notice>) -> Unit = {},
) : PagingSource<Int, Notice>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Notice> {
        var cursor = params.key ?: 0
        var next: Int? = null
        var scanned = 0
        val filtered = mutableListOf<Notice>()
        do {
            val outcome = transit.notices(cursor = cursor, pageSize = params.loadSize)
            val page = outcome.getOrNull()
            if (page == null) {
                return LoadResult.Error(
                    NoticeLoadException(outcome.errorOrNull() ?: TransitError.Network()),
                )
            }
            if (cursor == 0) onFirstPage(page.items) // 只采样首页:数据形状事实,与筛选无关
            filtered += page.items.filter { filter.matches(it) }
            next = page.nextCursor
            next?.let { cursor = it }
            scanned++
        } while (filtered.isEmpty() && next != null && scanned < MAX_SCAN_PAGES)
        return LoadResult.Page(
            data = filtered,
            prevKey = null,
            nextKey = next,
        )
    }

    override fun getRefreshKey(state: PagingState<Int, Notice>): Int? =
        state.anchorPosition?.let { anchor -> (anchor / PAGE_SIZE) * PAGE_SIZE }

    companion object {
        const val PAGE_SIZE = 20

        /** 单次加载最多向后翻的页数:筛选结果为空时继续找匹配项,避免 UI 永远空白。 */
        private const val MAX_SCAN_PAGES = 10
    }
}

/**
 * 保留 [TransitError] 类型的分页异常:Paging3 只接受 Throwable,
 * 但 UI 需要区分 Unsupported / Network / Parse,不能统一回退成「网络异常」。
 */
class NoticeLoadException(val error: TransitError) : Exception(error.message)
