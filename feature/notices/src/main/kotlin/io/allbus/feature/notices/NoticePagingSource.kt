package io.allbus.feature.notices

import androidx.paging.PagingSource
import androidx.paging.PagingState
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Notice
import io.allbus.core.model.TransitError
import io.allbus.core.model.fold

/** 公告分页源:client.notices(cursor, pageSize) → LoadResult。 */
class NoticePagingSource(
    private val transit: TransitClient,
) : PagingSource<Int, Notice>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Notice> =
        transit.notices(cursor = params.key ?: 0, pageSize = params.loadSize).fold(
            onOk = { page ->
                LoadResult.Page(
                    data = page.items,
                    prevKey = null,
                    nextKey = page.nextCursor,
                )
            },
            onErr = { error ->
                LoadResult.Error(error.asThrowable())
            },
        )

    override fun getRefreshKey(state: PagingState<Int, Notice>): Int? =
        state.anchorPosition?.let { anchor -> (anchor / PAGE_SIZE) * PAGE_SIZE }

    companion object {
        const val PAGE_SIZE = 20
    }
}

private fun TransitError.asThrowable(): Throwable = Exception(message ?: "backend error")
