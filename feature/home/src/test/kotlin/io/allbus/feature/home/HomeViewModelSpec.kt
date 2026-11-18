package io.allbus.feature.home

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.database.BrowseHistoryDao
import io.allbus.core.database.BrowseHistoryEntity
import io.allbus.core.database.FavoriteDao
import io.allbus.core.database.FavoriteEntity
import io.allbus.core.database.SearchHistoryDao
import io.allbus.core.database.SearchHistoryEntity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** HomeViewModel:历史/收藏合并(docs/architecture.md §11/§12)。 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `combines history and favorites newest first`() = runTest(dispatcher) {
        val searchHistoryDao = HomeFakeSearchHistoryDao()
        val browseHistoryDao = HomeFakeBrowseHistoryDao()
        val favoriteDao = HomeFakeFavoriteDao()
        val history = HistoryRepository(searchHistoryDao, browseHistoryDao, clock = { 1L })
        val favorites = FavoriteRepository(favoriteDao, clock = { 2L })
        history.recordBrowseRoute(io.allbus.core.model.RouteSummary(RouteId("1"), "1路"))
        favorites.toggleStop(StopSummary(StopId("s1"), "中心站"))
        advanceUntilIdle()

        val vm = HomeViewModel(history, favorites)
        vm.state.test {
            var state = awaitItem()
            if (state.history.isEmpty()) state = awaitItem()
            assertEquals(listOf("1路"), state.history.map { it.name })
            assertEquals(listOf("中心站"), state.favorites.map { it.name })
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }
}

private class HomeFakeSearchHistoryDao : SearchHistoryDao {
    val items = mutableListOf<SearchHistoryEntity>()
    private val state = MutableStateFlow<List<SearchHistoryEntity>>(emptyList())
    private var nextId = 1L

    override fun recent(limit: Int): Flow<List<SearchHistoryEntity>> =
        state.map { list -> list.sortedByDescending { it.ts }.take(limit) }

    override suspend fun insert(entry: SearchHistoryEntity) {
        items += entry.copy(id = nextId++)
        state.value = items.toList()
    }

    override suspend fun deleteByRef(kind: String, refId: String?) {
        items.removeAll { it.kind == kind && it.refId == refId }
        state.value = items.toList()
    }

    override suspend fun deleteById(id: Long) {
        items.removeAll { it.id == id }
        state.value = items.toList()
    }

    override suspend fun clear() {
        items.clear()
        state.value = emptyList()
    }
}

private class HomeFakeBrowseHistoryDao : BrowseHistoryDao {
    val items = mutableListOf<BrowseHistoryEntity>()
    private val state = MutableStateFlow<List<BrowseHistoryEntity>>(emptyList())
    private var nextId = 1L

    override fun recent(limit: Int): Flow<List<BrowseHistoryEntity>> =
        state.map { list -> list.sortedByDescending { it.ts }.take(limit) }

    override fun recentRoutes(limit: Int): Flow<List<BrowseHistoryEntity>> =
        state.map { list -> list.filter { it.kind == "route" }.sortedByDescending { it.ts }.take(limit) }

    override suspend fun insert(entry: BrowseHistoryEntity) {
        items += entry.copy(id = nextId++)
        state.value = items.toList()
    }

    override suspend fun deleteByRef(kind: String, refId: String) {
        items.removeAll { it.kind == kind && it.refId == refId }
        state.value = items.toList()
    }

    override suspend fun deleteById(id: Long) {
        items.removeAll { it.id == id }
        state.value = items.toList()
    }

    override suspend fun clear() {
        items.clear()
        state.value = emptyList()
    }
}

private class HomeFakeFavoriteDao : FavoriteDao {
    val items = mutableMapOf<String, FavoriteEntity>()
    private val state = MutableStateFlow<List<FavoriteEntity>>(emptyList())

    override fun all(): Flow<List<FavoriteEntity>> = state.map { list -> list.sortedByDescending { it.ts } }

    override suspend fun exists(key: String): Boolean = key in items

    override fun existsFlow(key: String): Flow<Boolean> = state.map { list -> list.any { it.key == key } }

    override suspend fun upsert(entry: FavoriteEntity) {
        items[entry.key] = entry
        state.value = items.values.toList()
    }

    override suspend fun delete(entry: FavoriteEntity) {
        items.remove(entry.key)
        state.value = items.values.toList()
    }
}
