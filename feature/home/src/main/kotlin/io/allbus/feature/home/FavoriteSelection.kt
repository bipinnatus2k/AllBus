package io.allbus.feature.home

import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind

/**
 * 「我的关注」分段(工单 11):线路 / 站点,与 [FavoriteKind] 一一对应,默认线路。
 * 分段只决定当前列表展示哪一类收藏,不改选择集合本身(见 [FavoriteEditState])。
 */
enum class FavoriteSegment {
    ROUTE,
    STOP,
    ;

    /** 与收藏类型一一对应;切换分段 = 换成对应类型的全量条目。 */
    val kind: FavoriteKind
        get() = when (this) {
            ROUTE -> FavoriteKind.ROUTE
            STOP -> FavoriteKind.STOP
        }

    companion object {
        /** 默认选中「线路」(设计稿「我的关注/编辑态」)。 */
        val Default = ROUTE

        fun fromIndex(index: Int): FavoriteSegment = when (index) {
            1 -> STOP
            else -> ROUTE
        }
    }
}

/** 当前分段下可展示的收藏条目(保序,按 [FavoriteEditState.all] 的 ts 降序)。 */
internal fun List<FavoriteEntry>.forSegment(segment: FavoriteSegment): List<FavoriteEntry> =
    filter { it.type == segment.kind }

/**
 * 「我的关注」编辑态选择状态(纯逻辑,便于单测)。
 *
 * 口径(工单 11 选定并在此写明):
 * - 浏览态不产生选择;进入编辑态后点行切换选中。
 * - 分段切换**保留双分段各自的选择**(选中集合以条目 rowKey 为键,跨分段不清空);
 *   「全选」只作用于**当前分段**的条目(半选由此判定)。
 * - 底部「取消关注 (N)」的 N = **总选中条数**(两段合计),点击批量删除两段选中的全部条目。
 *   这样计数与实际删除集合一致,不会出现「还有选中却删不掉」的隐藏项。
 * - 已删除/已不存在的条目,其选中键在状态刷新时自动剪除(见 [pruned])。
 */
data class FavoriteEditState(
    /** 是否处于编辑态(浏览态为 false)。 */
    val editing: Boolean = false,
    /** 当前分段;浏览态同样保留分段展示,默认线路。 */
    val segment: FavoriteSegment = FavoriteSegment.Default,
    /** 已选条目键(rowKey 集合),跨分段保留。 */
    val selectedKeys: Set<String> = emptySet(),
    /** 全量收藏条目(ts 降序),由收藏流提供;选择与全选/半选都以此为据。 */
    val all: List<FavoriteEntry> = emptyList(),
) {

    /** 当前分段可见条目。 */
    val visible: List<FavoriteEntry> get() = all.forSegment(segment)

    /** 当前分段已选条目。 */
    val visibleSelected: List<FavoriteEntry> get() = visible.filter { it.rowKey() in selectedKeys }

    /** 全部已选条目(两段合计,批量删除的实际集合)。 */
    val selectedEntries: List<FavoriteEntry> get() = all.filter { it.rowKey() in selectedKeys }

    /** 底部操作栏计数 N:总选中条数(两段合计)。 */
    val selectedCount: Int get() = selectedEntries.size

    /** 当前分段是否全选(半选 = 已选非空但未全选;空分段不算全选)。 */
    val allVisibleSelected: Boolean
        get() = visible.isNotEmpty() && visibleSelected.size == visible.size

    /** 当前分段半选态(部分选中);「全选」按钮据此切换为取消/全选。 */
    val someVisibleSelected: Boolean
        get() = visibleSelected.isNotEmpty() && !allVisibleSelected

    /** 进入编辑态(清空选择,避免上一次残留)。 */
    fun enterEdit(): FavoriteEditState = copy(editing = true, selectedKeys = emptySet())

    /** 退出编辑态(清空选择)。 */
    fun exitEdit(): FavoriteEditState = copy(editing = false, selectedKeys = emptySet())

    /** 切换分段;选择跨段保留(不清空)。 */
    fun selectSegment(segment: FavoriteSegment): FavoriteEditState = copy(segment = segment)

    /** 切换单条选中(编辑态点行)。 */
    fun toggle(entry: FavoriteEntry): FavoriteEditState {
        val key = entry.rowKey()
        return copy(selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key)
    }

    /**
     * 当前分段全选/取消全选:当前分段已全选时只取消本段选择(另一段选择保留);
     * 否则补齐本段全部条目。
     */
    fun toggleSelectAllVisible(): FavoriteEditState = if (visible.isEmpty()) {
        this
    } else if (allVisibleSelected) {
        copy(selectedKeys = selectedKeys - visible.map { it.rowKey() }.toSet())
    } else {
        copy(selectedKeys = selectedKeys + visible.map { it.rowKey() })
    }

    /** 收藏流刷新后换入最新全量条目并剪除已不存在的选中键(防删后残留计数)。 */
    fun withAll(entries: List<FavoriteEntry>): FavoriteEditState = pruned(copy(all = entries))

    /** 批量删除完成后的状态:清空选择并保持编辑态(列表由收藏流即时刷新)。 */
    fun afterBatchDelete(): FavoriteEditState = copy(selectedKeys = emptySet())

    /** 单条删除完成后的状态:从选择中摘除该条(其余选择保留)。 */
    fun afterSingleDelete(entry: FavoriteEntry): FavoriteEditState =
        copy(selectedKeys = selectedKeys - entry.rowKey())

    private fun pruned(state: FavoriteEditState): FavoriteEditState {
        val alive = state.all.map { it.rowKey() }.toSet()
        val kept = state.selectedKeys.intersect(alive)
        return if (kept == state.selectedKeys) state else state.copy(selectedKeys = kept)
    }
}

/** 状态发射的纯变换:换入最新收藏全量并剪除失效选择(供 ViewModel 单测直调)。 */
fun FavoriteEditState.onFavoritesChanged(entries: List<FavoriteEntry>): FavoriteEditState = withAll(entries)
