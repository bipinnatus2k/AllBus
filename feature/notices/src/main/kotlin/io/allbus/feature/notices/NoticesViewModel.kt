package io.allbus.feature.notices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.NoticeReadRepository
import io.allbus.core.model.Notice
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 公告屏:游标分页(Paging3)+ 本地已读/筛选/排序/分组。
 *
 * 本地状态(已读 id、作用域分段、升降序)不再重建 Pager、也不对 PagingData 二次变换
 * (`PagingData` 同一实例只允许变换一次):分页源只负责按游标加载原始公告并把成功页回传到
 * [loadedNotices];排序/分组/作用域过滤在 [NoticeListLogic] 纯函数里对已加载集合做。
 *
 * 已读写路径:`NoticeReadRepository.readIds()` 持续观察并合并进 [rows]/[unreadCount],
 * 点击卡片 `markRead(id)`,菜单「一键已读」`markAllRead()` 把当前已加载公告全部标记已读。
 */
class NoticesViewModel(
    private val transit: TransitClient,
    private val readRepository: NoticeReadRepository,
    private val now: () -> Instant = Instant::now,
    /** 公告内存缓存：与详情页共享，列表加载成功的页写入，详情优先命中免翻页。 */
    private val cache: NoticeCache = NoticeCache(),
) : ViewModel() {

    private val scopeFilterState = MutableStateFlow(NoticeScopeFilter.ALL)
    val scopeFilter: StateFlow<NoticeScopeFilter> = scopeFilterState.asStateFlow()

    private val sortOrderState = MutableStateFlow(NoticeSortOrder.NEWEST_FIRST)
    val sortOrder: StateFlow<NoticeSortOrder> = sortOrderState.asStateFlow()

    /** 已读公告 id 集合(来自 NoticeReadRepository 流,随写入实时更新)。 */
    val readIds: StateFlow<Set<String>> = readRepository.readIds()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val loadedNotices = MutableStateFlow<List<Notice>>(emptyList())

    /** 分组/排序/作用域过滤后的渲染行;组头只在未读/已读两组同时存在时产生。 */
    val rows: StateFlow<List<NoticeListRow>> = combine(
        loadedNotices,
        readIds,
        scopeFilterState,
        sortOrderState,
    ) { notices, read, filter, sort ->
        buildNoticeRows(notices, read, filter, sort, now())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 头部未读数:当前筛选结果中尚未读的条数。 */
    val unreadCount: StateFlow<Int> = combine(
        loadedNotices,
        readIds,
        scopeFilterState,
    ) { notices, read, filter ->
        countUnread(notices, read, filter)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /**
     * Paging3 流:仅做游标分页;`cachedIn` 后不再施加任何 PagingData 变换。
     * 页面加载成功经 [NoticePagingSource] 回传 [onNoticesLoaded] 更新本地已加载集合。
     */
    val notices: Flow<PagingData<Notice>> = Pager(
        config = PagingConfig(pageSize = NoticePagingSource.PAGE_SIZE, initialLoadSize = NoticePagingSource.PAGE_SIZE),
        pagingSourceFactory = { NoticePagingSource(transit, onPageLoaded = ::onNoticesLoaded) },
    ).flow.cachedIn(viewModelScope)

    fun setScopeFilter(filter: NoticeScopeFilter) {
        scopeFilterState.value = filter
    }

    fun setSortOrder(order: NoticeSortOrder) {
        sortOrderState.value = order
    }

    /** 点击公告卡:进入详情即视为已读。 */
    fun markRead(id: String) {
        if (id.isBlank()) return
        viewModelScope.launch { readRepository.markRead(id) }
    }

    /** 一键已读:把当前已加载的公告全部标记已读(未翻到的后续页不在本地集合内,保持未读)。 */
    fun markAllRead() {
        val loaded = loadedNotices.value
        if (loaded.isEmpty()) return
        viewModelScope.launch { readRepository.markAllRead(loaded) }
    }

    /**
     * 分页加载回调(PagingSource 成功页):
     * - Refresh(reset=true):整体替换已加载集合并去重;
     * - Append(reset=false):按 id 合并追加(后到的同 id 覆盖旧值)。
     */
    internal fun onNoticesLoaded(notices: List<Notice>, reset: Boolean) {
        cache.put(notices)
        loadedNotices.update { current ->
            if (reset) {
                notices.distinctBy { it.id }
            } else {
                val byId = LinkedHashMap<String, Notice>(current.size + notices.size)
                current.forEach { notice -> byId[notice.id] = notice }
                notices.forEach { notice -> byId[notice.id] = notice }
                byId.values.toList()
            }
        }
    }
}
