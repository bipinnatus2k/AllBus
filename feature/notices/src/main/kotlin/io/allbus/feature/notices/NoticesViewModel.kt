package io.allbus.feature.notices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeSeverity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest

/**
 * 公告屏:Paging3 游标分页(docs/transit-api-v1.md §2.6)+ 数据源内严重度筛选。
 *
 * 筛选必须重建 Pager,而不是在 PagingData 上反复 apply `filter {}`:
 * 同一个 PagingData 实例不允许二次变换,否则第二次点 chip 会直接抛异常(闪退)。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NoticesViewModel(private val transit: TransitClient) : ViewModel() {

    /**
     * 数据源是否真的提供了严重度分类:全部 UNKNOWN 时筛选 chips 应降级隐藏(数据形状驱动,
     * 非能力声明——声明了 NOTICE_SCOPES 的 feed 仍可能全部无分类)。
     * 重建 Pager 时重置:换后端/切筛选不残留上一数据源的结论;首页采样后按事实赋值。
     */
    private val severityAvailable = MutableStateFlow(false)
    val showSeverityFilter: StateFlow<Boolean> = severityAvailable.asStateFlow()

    private val severityFilterState = MutableStateFlow(NoticeSeverityFilter.ALL)

    val severityFilter: StateFlow<NoticeSeverityFilter> = severityFilterState.asStateFlow()

    /** 筛选只影响数据源取数(游标/页大小契约不变),切换时重建 Pager 并重新从游标 0 拉取。 */
    val notices: Flow<PagingData<Notice>> = severityFilterState
        .flatMapLatest { filter ->
            severityAvailable.value = false // 新数据源:降级结论从零采样
            Pager(
                config = PagingConfig(pageSize = 20, initialLoadSize = 20),
                pagingSourceFactory = {
                    NoticePagingSource(transit, filter) { firstPage ->
                        severityAvailable.value = firstPage.any { it.severity != NoticeSeverity.UNKNOWN }
                    }
                },
            ).flow
        }
        .cachedIn(viewModelScope)

    fun setSeverityFilter(filter: NoticeSeverityFilter) {
        severityFilterState.value = filter
    }
}
