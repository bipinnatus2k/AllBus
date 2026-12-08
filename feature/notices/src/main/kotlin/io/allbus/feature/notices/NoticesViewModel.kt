package io.allbus.feature.notices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Notice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine

/** 公告屏:Paging3 游标分页(docs/transit-api-v1.md §2.6)+ 本地严重度筛选。 */
class NoticesViewModel(transit: TransitClient) : ViewModel() {

    private val pager = Pager(
        config = PagingConfig(pageSize = 20, initialLoadSize = 20),
        pagingSourceFactory = { NoticePagingSource(transit) },
    )

    private val severityFilterState = MutableStateFlow(NoticeSeverityFilter.ALL)

    val severityFilter: StateFlow<NoticeSeverityFilter> = severityFilterState.asStateFlow()

    /** 筛选只丢弃已加载页中的不匹配项,不改变游标/页大小契约。 */
    val notices: Flow<PagingData<Notice>> = combine(pager.flow, severityFilterState) { data, filter ->
        data.filter { filter.matches(it) }
    }.cachedIn(viewModelScope)

    fun setSeverityFilter(filter: NoticeSeverityFilter) {
        severityFilterState.value = filter
    }
}
