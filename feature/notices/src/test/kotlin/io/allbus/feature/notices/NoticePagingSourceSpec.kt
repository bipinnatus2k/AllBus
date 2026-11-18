package io.allbus.feature.notices

import androidx.paging.PagingSource
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Capability
import io.allbus.core.model.Notice
import io.allbus.core.model.Page
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import java.time.Clock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** NoticePagingSource:游标分页 + 错误映射(docs/architecture.md §11/§12)。 */
class NoticePagingSourceSpec {

    @Test
    fun `loads pages and carries next cursor`() = runTest {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.NOTICES)))
        fake.noticesHandler = { cursor, pageSize ->
            TransitOutcome.Ok(
                Page(
                    items = (cursor until cursor + 2).map { notice(it) },
                    nextCursor = if (cursor == 0) 20 else null,
                ),
            )
        }
        val source = NoticePagingSource(client(fake))

        val refresh = source.load(refreshParams(key = null))
        assertTrue(refresh is PagingSource.LoadResult.Page)
        val page = refresh as PagingSource.LoadResult.Page
        assertEquals(listOf("n0", "n1"), page.data.map(Notice::id))
        assertEquals(20, page.nextKey)

        val append = source.load(appendParams(key = 20))
        assertTrue(append is PagingSource.LoadResult.Page)
        val next = append as PagingSource.LoadResult.Page
        assertEquals(listOf("n20", "n21"), next.data.map(Notice::id))
        assertEquals(null, next.nextKey)
    }

    @Test
    fun `backend errors surface as LoadResult Error`() = runTest {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.NOTICES)))
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Err(TransitError.Network(message = "离线"))
        }
        val result = NoticePagingSource(client(fake)).load(refreshParams(key = null))
        assertTrue(result is PagingSource.LoadResult.Error)
    }

    private fun notice(index: Int) = Notice(
        id = "n$index",
        title = "公告 $index",
        body = "内容 $index",
    )

    private fun refreshParams(key: Int?) = PagingSource.LoadParams.Refresh(
        key = key,
        loadSize = NoticePagingSource.PAGE_SIZE,
        placeholdersEnabled = false,
    )

    private fun appendParams(key: Int) = PagingSource.LoadParams.Append(
        key = key,
        loadSize = NoticePagingSource.PAGE_SIZE,
        placeholdersEnabled = false,
    )

    private fun client(backend: FakeBackend): TransitClient {
        val clock = Clock.systemUTC()
        val poller = PollEngine(clock)
        val cache = RouteDetailCache(clock)
        val orchestrator = RealtimeOrchestrator(CapabilityResolver(cache), poller, clock)
        return TransitClient(
            registry = BackendRegistry(listOf(backend)),
            orchestrator = orchestrator,
            detailCache = cache,
            poller = poller,
            selector = BackendSelector { null },
            clock = clock,
        )
    }
}
