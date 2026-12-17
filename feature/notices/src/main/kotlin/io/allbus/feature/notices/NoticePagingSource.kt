package io.allbus.feature.notices

import androidx.paging.PagingSource
import androidx.paging.PagingState
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Notice
import io.allbus.core.model.TransitError

/**
 * 公告分页源:client.notices(cursor, pageSize) → LoadResult。
 * 严重度/作用域筛选/排序/分组全部在本地已加载集合上完成(不在此处过滤,也不再重建 Pager)。
 * [onPageLoaded] 把成功加载的页回传给 ViewModel:reset=true 表示 Refresh(重置已加载集合),
 * false 表示 Append(追加并去重)。
 */
class NoticePagingSource(
    private val transit: TransitClient,
    private val onPageLoaded: (items: List<Notice>, reset: Boolean) -> Unit = { _, _ -> },
) : PagingSource<Int, Notice>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Notice> {
        val cursor = params.key ?: 0
        val outcome = transit.notices(cursor = cursor, pageSize = params.loadSize)
        val page = outcome.getOrNull()
            ?: return LoadResult.Error(
                NoticeLoadException(outcome.errorOrNull() ?: TransitError.Network()),
            )
        onPageLoaded(page.items, params is LoadParams.Refresh)
        return LoadResult.Page(
            data = page.items,
            prevKey = null,
            nextKey = page.nextCursor,
        )
    }

    override fun getRefreshKey(state: PagingState<Int, Notice>): Int? =
        state.anchorPosition?.let { anchor -> (anchor / PAGE_SIZE) * PAGE_SIZE }

    companion object {
        const val PAGE_SIZE = 20
    }
}

/**
 * 保留 [TransitError] 类型的分页异常:Paging3 只接受 Throwable,
 * 但 UI 需要区分 Unsupported / Network / Parse,不能统一回退成「网络异常」。
 */
class NoticeLoadException(val error: TransitError) : Exception(error.message)
