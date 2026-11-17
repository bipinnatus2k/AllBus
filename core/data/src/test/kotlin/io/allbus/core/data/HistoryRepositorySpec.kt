package io.allbus.core.data

import io.allbus.core.database.SearchHistoryDao
import io.allbus.core.database.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryRepositorySpec {

    @Test
    fun `recordQuery 去重_同一查询只保留一行`() = runTest {
        val dao = FakeHistoryDao()
        val repo = HistoryRepository(dao, clock = { 7L })

        repo.recordQuery("1路")
        repo.recordQuery("1路")

        assertEquals(1, dao.items.size)
        assertEquals("query", dao.items.single().kind)
        assertEquals("1路", dao.items.single().refId)
    }
}

private class FakeHistoryDao : SearchHistoryDao {
    val items = mutableListOf<SearchHistoryEntity>()
    private val state = MutableStateFlow<List<SearchHistoryEntity>>(emptyList())
    private var nextId = 1L

    override fun recent(limit: Int): Flow<List<SearchHistoryEntity>> =
        state.map { list -> list.sortedByDescending { it.ts }.take(limit) }

    override suspend fun insert(entry: SearchHistoryEntity) {
        items += entry.copy(id = nextId++)
        state.value = items.toList()
    }

    override suspend fun deleteByRef(kind: String, refId: String) {
        items.removeAll { it.kind == kind && it.refId == refId }
        state.value = items.toList()
    }

    override suspend fun clear() {
        items.clear()
        state.value = emptyList()
    }
}