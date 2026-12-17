package io.allbus.core.datastore

import app.cash.turbine.test
import io.allbus.core.model.Notice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 公告已读状态语义(JVM):单条/批量/一键已读、流式读取、上限裁剪、损坏降级。 */
class NoticeReadRepositorySpec {

    @Test
    fun `默认没有已读公告`() = runTest {
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore())
        assertEquals(emptySet<String>(), repo.readIds().first())
    }

    @Test
    fun `markRead 单条写入并可从流中观察`() = runTest {
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore(), clock = { 100L })

        repo.markRead("n1")

        assertEquals(setOf("n1"), repo.readIds().first())
    }

    @Test
    fun `markRead 一组公告_空白id忽略且重复只记一次`() = runTest {
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore(), clock = { 100L })

        repo.markRead(listOf("n1", "n2", "n1", "  "))

        assertEquals(setOf("n1", "n2"), repo.readIds().first())
    }

    @Test
    fun `markAllRead 把传入的公告全部标记为已读`() = runTest {
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore(), clock = { 100L })
        val notices = listOf(notice("n1"), notice("n2"))

        repo.markAllRead(notices)

        assertEquals(setOf("n1", "n2"), repo.readIds().first())
    }

    @Test
    fun `readIds 持续观察新写入的已读公告`() = runTest {
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore(), clock = { 100L })

        repo.readIds().test {
            assertEquals(emptySet<String>(), awaitItem())
            repo.markRead("n1")
            assertEquals(setOf("n1"), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `已读集合按上限裁剪_最旧的先被清掉`() = runTest {
        var now = 0L
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore(), clock = { now }, maxEntries = 3)

        now = 1L
        repo.markRead("n1")
        now = 2L
        repo.markRead("n2")
        now = 3L
        repo.markRead("n3")
        now = 4L
        repo.markRead("n4")

        val ids = repo.readIds().first()
        assertEquals(3, ids.size)
        assertFalse("最旧的已读记录应被裁掉", "n1" in ids)
        assertTrue(setOf("n2", "n3", "n4").containsAll(ids))
    }

    @Test
    fun `重复标记已有公告刷新时刻_不会被裁剪掉`() = runTest {
        var now = 0L
        val repo = NoticeReadRepository(InMemoryPreferencesDataStore(), clock = { now }, maxEntries = 2)

        now = 1L
        repo.markRead("n1")
        now = 2L
        repo.markRead("n2")
        // n1 再次被标记(例如用户重新点开),刷新为最新,裁剪时应保留
        now = 3L
        repo.markRead("n1")
        now = 4L
        repo.markRead("n3")

        assertEquals(setOf("n1", "n3"), repo.readIds().first())
    }

    @Test
    fun `上限必须为正`() {
        val error = runCatching { NoticeReadRepository(InMemoryPreferencesDataStore(), maxEntries = 0) }
        assertTrue(error.isFailure)
    }

    private fun notice(id: String) = Notice(id = id, title = "标题", body = "正文")
}
