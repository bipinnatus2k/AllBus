package io.allbus.feature.notices

import io.allbus.core.model.Notice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * 公告内存缓存（工单 10）：列表页成功加载的页写入，详情页优先命中，
 * 避免从第 0 页重新翻页查找目标公告。
 *
 * 仅进程内（不做持久化）：公告来自远端分页、本地没有公告表。
 * 容量有界（[MAX_ENTRIES]），按最近写入淘汰最旧条目，避免长时间使用无界增长。
 */
class NoticeCache {
    private val state = MutableStateFlow<Map<String, Notice>>(emptyMap())

    fun put(notices: Collection<Notice>) {
        if (notices.isEmpty()) return
        state.update { current ->
            val merged = LinkedHashMap<String, Notice>(current.size + notices.size)
            merged.putAll(current)
            notices.forEach { notice ->
                merged.remove(notice.id)
                merged[notice.id] = notice
            }
            while (merged.size > MAX_ENTRIES) {
                merged.remove(merged.keys.first())
            }
            merged
        }
    }

    fun get(id: String): Notice? = state.value[id]

    fun clear() {
        state.value = emptyMap()
    }

    private companion object {
        const val MAX_ENTRIES = 200
    }
}
