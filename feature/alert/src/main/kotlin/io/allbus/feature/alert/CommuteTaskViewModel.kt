package io.allbus.feature.alert

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.alerting.CommuteRoute
import io.allbus.core.alerting.CommuteTask
import io.allbus.core.alerting.CommuteTaskRepository
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 定时通勤推送列表页状态(工单 14):任务列表来自 [CommuteTaskRepository.all] 流,
 * 启用开关直接写 [CommuteTaskRepository.setEnabled](协调器自动重排/撤销)。
 */
class CommuteTasksViewModel(
    private val tasks: CommuteTaskRepository,
) : ViewModel() {

    val uiState: StateFlow<List<CommuteTask>> = tasks.all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch { tasks.setEnabled(id, enabled) }
    }
}

/**
 * 通勤任务编辑页状态(工单 14)。
 *
 * - 任务参数 [taskId]:null = 新建(默认值见 [CommuteTaskDraft.create]),非空 = 按 id 读
 *   [CommuteTaskRepository.byId],保留 lastTriggeredAtMs;
 * - 站点不再在编辑页选择:任务就绪且 stop 为空时自动绑定第一个收藏站点(无收藏站点则保留空并走校验提示);
 * - 推送线路只从收藏流([FavoriteRepository.allFavorites])取关注条目,不伪造数据;
 * - 保存走显式保存按钮(不自动保存):校验通过后 [CommuteTaskRepository.save]。
 */
class CommuteTaskEditViewModel(
    private val tasks: CommuteTaskRepository,
    private val favorites: FavoriteRepository,
    taskId: Long?,
) : ViewModel() {

    data class EditState(
        val draft: CommuteTaskDraft = CommuteTaskDraft.create(),
        val loaded: Boolean = false,
        val notFound: Boolean = false,
        val favoriteStops: List<FavoriteEntry> = emptyList(),
        val favoriteRoutes: List<CommuteRoute> = emptyList(),
    )

    private val draft = MutableStateFlow(CommuteTaskDraft.create())
    private val loaded = MutableStateFlow<Loaded?>(null)

    val uiState: StateFlow<EditState> = combine(
        draft,
        loaded,
        favorites.allFavorites(),
    ) { current, state, favs ->
        EditState(
            draft = current,
            loaded = state != null,
            notFound = state == Loaded.NotFound,
            favoriteStops = favoritesToCommuteStops(favs),
            favoriteRoutes = favoritesToCommuteRoutes(favs),
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        EditState(),
    )

    init {
        if (taskId == null) {
            loaded.value = Loaded.Ready
        } else {
            viewModelScope.launch {
                val task = tasks.byId(taskId)
                if (task == null) {
                    loaded.value = Loaded.NotFound
                } else {
                    draft.value = CommuteTaskDraft.fromTask(task)
                    loaded.value = Loaded.Ready
                }
            }
        }
        autoBindDefaultStop()
    }

    /** 任务就绪后按收藏流补齐空站点(新建/旧任务缺站),避免调度器拿到空 stopId。 */
    private fun autoBindDefaultStop() {
        viewModelScope.launch {
            combine(loaded, favorites.allFavorites()) { state, favs ->
                state to favoritesToCommuteStops(favs)
            }.collect { (state, stops) ->
                if (state == Loaded.Ready) {
                    draft.update { it.bindDefaultStop(stops) }
                }
            }
        }
    }

    /** 设置/切换编辑草稿字段(纯内存,不落库)。 */
    fun update(transform: (CommuteTaskDraft) -> CommuteTaskDraft) {
        draft.value = transform(draft.value)
    }

    /** 保存当前草稿;校验不通过不落库。成功后返回列表(由界面决定何时回退)。 */
    suspend fun save(): Boolean {
        val current = draft.value
        if (!current.canSave) return false
        tasks.save(current.toTask())
        return true
    }

    /** 删除当前编辑中的任务(新建草稿删除直接返回,不触数据库)。 */
    suspend fun delete() {
        val id = draft.value.id
        if (id != 0L) tasks.delete(id)
    }

    private sealed interface Loaded {
        data object Ready : Loaded
        data object NotFound : Loaded
    }
}
