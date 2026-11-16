package io.allbus.ui.screen.notification

import android.util.Log
import android.widget.Toast
import androidx.paging.PagingSource
import androidx.paging.PagingState
import io.allbus.AllBusApplication
import io.allbus.officalapi.ktor.api.client
import io.lunascope.bus.network.bean.NewInfo

class NoticePagingSource : PagingSource<Int, NewInfo>() {

    private val TAG = this.javaClass.simpleName

    override fun getRefreshKey(state: PagingState<Int, NewInfo>): Int? {
        return null
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, NewInfo> {

        val currentPage = params.key ?: 1
        val pageSize = params.loadSize
        Log.d(TAG, "currentPage: $currentPage")
        Log.d(TAG, "pageSize: $pageSize")

        // 传入当前页码，每页大小，然后请求数据。网络请求封装在repository

        client.getNewInfo(currentPage).fold(
            onSuccess = { responseList ->
                return LoadResult.Page(
                    data = responseList,
                    prevKey = if (currentPage == 1) null else currentPage - 1,
                    nextKey = if (currentPage < responseList.size) currentPage + 1 else null
                )
            },
            onFailure = { e ->
                e.printStackTrace()
                Toast.makeText(AllBusApplication.appContext, e.localizedMessage, Toast.LENGTH_LONG)
                    .show()
                return LoadResult.Error(e)
            }
        )
    }
}