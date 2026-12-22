package io.allbus.feature.alert

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import io.allbus.core.alerting.CommuteRepeat
import io.allbus.core.alerting.CommuteRoute
import io.allbus.core.alerting.CommuteTaskRepository
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.database.CommuteTaskDao
import io.allbus.core.database.CommuteTaskEntity
import io.allbus.core.database.FavoriteDao
import io.allbus.core.database.FavoriteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 工单 14 VM:列表启停/保存/删除落库、编辑保留触发状态、收藏来源拆分。 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommuteTaskViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun tasksVm(dao: FakeCommuteTaskDao): CommuteTasksViewModel =
        CommuteTasksViewModel(CommuteTaskRepository(dao))

    private fun editVm(
        taskDao: FakeCommuteTaskDao,
        favDao: FakeFavoriteDao,
        taskId: Long?,
    ): CommuteTaskEditViewModel = CommuteTaskEditViewModel(
        tasks = CommuteTaskRepository(taskDao),
        favorites = FavoriteRepository(favDao),
        taskId = taskId,
    )

    @Test
    fun `列表启停直接落库`() = runTest(dispatcher) {
        val dao = FakeCommuteTaskDao()
        dao.upsert(
            CommuteTaskEntity(
                stopId = "s1",
                stopName = "科技园②站",
                routes = "[]",
                hour = 8,
                minute = 0,
                repeatMode = "weekdays",
                enabled = true,
            ),
        )
        val vm = tasksVm(dao)
        vm.uiState.test {
            // WhileSubscribed 首帧为初始空列表,订阅后才收到 DAO 值
            var state = awaitItem()
            while (state.isEmpty()) state = awaitItem()
            val id = state.single().id
            assertTrue(state.single().enabled)

            vm.setEnabled(id, false)
            advanceUntilIdle()
            do {
                state = awaitItem()
            } while (state.single().enabled)
            assertFalse(state.single().enabled)
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `新建保存校验与落库`() = runTest(dispatcher) {
        val taskDao = FakeCommuteTaskDao()
        val favDao = FakeFavoriteDao()
        favDao.upsert(
            FavoriteEntity(key = "stop::s1", type = "stop", refId = "s1", name = "科技园②站", ts = 1),
        )
        favDao.upsert(
            FavoriteEntity(key = "route::r1", type = "route", refId = "r1", name = "B737", ts = 1),
        )
        val vm = editVm(taskDao, favDao, taskId = null)
        advanceUntilIdle()

        // 默认值:08:00 工作日启用;空站点自动绑定首个收藏站点,收藏来源已拆分(WhileSubscribed 经订阅读当前值)
        var state = awaitEditState(
            vm,
            predicate = { it.favoriteStops.isNotEmpty() && it.draft.stopId == "s1" },
        )
        assertEquals(8, state.draft.hour)
        assertEquals(CommuteRepeat.WEEKDAYS, state.draft.repeat)
        assertEquals("科技园②站", state.draft.stopName)
        assertEquals(listOf("s1"), state.favoriteStops.map { it.refId })
        assertEquals(listOf(CommuteRoute("r1", "B737")), state.favoriteRoutes)
        // 仅缺线路时校验仍未通过,保存返回 false 且不落库
        assertFalse(vm.save())
        assertTrue(taskDao.all().first().isEmpty())

        val route = state.favoriteRoutes.single()
        vm.update { it.copy(routes = listOf(route)) }
        assertTrue(awaitEditState(vm, predicate = { it.draft.canSave }).draft.canSave)
        assertTrue(vm.save())
        assertEquals(1, taskDao.all().first().size)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `无收藏站点时保持校验不可保存`() = runTest(dispatcher) {
        val taskDao = FakeCommuteTaskDao()
        val vm = editVm(taskDao, FakeFavoriteDao(), taskId = null)
        advanceUntilIdle()
        val state = awaitEditState(vm, predicate = { it.loaded })
        assertEquals(null, state.draft.stopId)
        assertEquals(null, state.draft.stopName)
        assertFalse(state.draft.canSave)
        assertFalse(vm.save())
        assertTrue(taskDao.all().first().isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun `编辑保留触发状态并可删除`() = runTest(dispatcher) {
        val taskDao = FakeCommuteTaskDao()
        val favDao = FakeFavoriteDao()
        val id = taskDao.upsert(
            CommuteTaskEntity(
                stopId = "s1",
                stopName = "科技园②站",
                routes = "[{\"id\":\"r1\",\"name\":\"B737\"}]",
                hour = 8,
                minute = 0,
                repeatMode = "weekdays",
                enabled = true,
                lastTriggeredAt = 1_700_000_000_000L,
            ),
        )
        val vm = editVm(taskDao, favDao, taskId = id)
        advanceUntilIdle()

        var state = awaitEditState(vm, predicate = { it.loaded && !it.notFound })
        assertTrue(state.loaded)
        assertFalse(state.notFound)
        assertEquals(id, state.draft.id)
        assertEquals(1_700_000_000_000L, state.draft.lastTriggeredAtMs)

        vm.update { it.copy(hour = 9, minute = 15) }
        assertTrue(vm.save())
        val saved = taskDao.byId(id)!!
        assertEquals(9, saved.hour)
        assertEquals(15, saved.minute)
        assertEquals(1_700_000_000_000L, saved.lastTriggeredAt)

        vm.delete()
        advanceUntilIdle()
        assertTrue(taskDao.all().first().isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun `编辑不存在任务标记未找到`() = runTest(dispatcher) {
        val vm = editVm(FakeCommuteTaskDao(), FakeFavoriteDao(), taskId = 999)
        advanceUntilIdle()
        val state = awaitEditState(vm, predicate = { it.notFound })
        assertTrue(state.notFound)
        vm.viewModelScope.cancel()
    }

    /** WhileSubscribed StateFlow 经订阅读当前值(首帧可能是初始值,故等条件满足为止)。 */
    private suspend fun awaitEditState(
        vm: CommuteTaskEditViewModel,
        predicate: (CommuteTaskEditViewModel.EditState) -> Boolean,
    ): CommuteTaskEditViewModel.EditState = kotlinx.coroutines.withTimeout(5_000) {
        vm.uiState.first { predicate(it) }
    }
}

/** 内存版通勤任务 DAO(自增 id,Flow 立即发射)。 */
private class FakeCommuteTaskDao : CommuteTaskDao {
    private val rows = mutableListOf<CommuteTaskEntity>()
    private val state = MutableStateFlow<List<CommuteTaskEntity>>(emptyList())
    private var nextId = 1L

    override fun enabledTasks(): Flow<List<CommuteTaskEntity>> =
        state.map { list -> list.filter { it.enabled } }

    override fun all(): Flow<List<CommuteTaskEntity>> = state

    override suspend fun byId(id: Long): CommuteTaskEntity? = rows.firstOrNull { it.id == id }

    override suspend fun upsert(task: CommuteTaskEntity): Long {
        val id = if (task.id == 0L) nextId++ else task.id
        val stored = task.copy(id = id)
        rows.removeAll { it.id == id }
        rows += stored
        state.value = rows.toList()
        return id
    }

    override suspend fun delete(task: CommuteTaskEntity) {
        rows.removeAll { it.id == task.id }
        state.value = rows.toList()
    }
}

/** 内存版收藏 DAO(V M 只读 all/subscribe 路径用)。 */
private class FakeFavoriteDao : FavoriteDao {
    private val rows = mutableListOf<FavoriteEntity>()
    private val state = MutableStateFlow<List<FavoriteEntity>>(emptyList())

    override fun all(): Flow<List<FavoriteEntity>> = state

    override fun recent(limit: Int): Flow<List<FavoriteEntity>> =
        state.map { it.take(limit) }

    override suspend fun exists(key: String): Boolean = rows.any { it.key == key }

    override fun existsFlow(key: String): Flow<Boolean> =
        state.map { list -> list.any { it.key == key } }

    override suspend fun upsert(entry: FavoriteEntity) {
        rows.removeAll { it.key == entry.key }
        rows += entry
        state.value = rows.toList()
    }

    override suspend fun delete(entry: FavoriteEntity) {
        rows.removeAll { it.key == entry.key }
        state.value = rows.toList()
    }

    override suspend fun deleteByKeys(keys: List<String>) {
        rows.removeAll { it.key in keys }
        state.value = rows.toList()
    }
}
