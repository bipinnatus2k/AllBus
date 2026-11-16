package io.allbus.feature.notices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Notice
import kotlinx.coroutines.flow.Flow

/** 公告屏:Paging3 游标分页(docs/transit-api-v1.md §2.6)。 */
class NoticesViewModel(transit: TransitClient) : ViewModel() {

    val notices: Flow<PagingData<Notice>> = Pager(
        config = PagingConfig(pageSize = 20, initialLoadSize = 20),
        pagingSourceFactory = { NoticePagingSource(transit) },
    ).flow.cachedIn(viewModelScope)
}
