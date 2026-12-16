package io.allbus.feature.search

import io.allbus.core.backend.BackendId
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.SiteId
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 搜索页纯逻辑(工单 08):分段过滤、本地计数、状态判定、最近浏览格式化/装配。 */
class SearchLogicSpec {

    private val site = SiteId(BackendId("fake.backend"))
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun route(id: String, name: String) =
        SearchResultItem.Route(site, RouteSummary(RouteId(id), name))

    private fun stop(id: String, name: String) =
        SearchResultItem.Stop(site, StopSummary(StopId(id), name))

    private fun sample(): List<SearchResultItem> =
        listOf(route("r1", "1路"), route("r2", "2路"), stop("s1", "中心站"))

    @Test
    fun `分段过滤_ALL全量_ROUTE只线路_STOP只站点_保持先线路后站点顺序`() {
        assertEquals(sample(), sample().associateFiltered(SearchFilterKind.ALL))
        assertEquals(
            listOf(route("r1", "1路"), route("r2", "2路")),
            sample().associateFiltered(SearchFilterKind.ROUTE),
        )
        assertEquals(
            listOf(stop("s1", "中心站")),
            sample().associateFiltered(SearchFilterKind.STOP),
        )
        // 穿插输入时只删另一组,组内顺序不变
        val mixed = listOf(stop("s1", "甲站"), route("r1", "1路"), stop("s2", "乙站"))
        assertEquals(
            listOf(route("r1", "1路")),
            mixed.associateFiltered(SearchFilterKind.ROUTE),
        )
    }

    @Test
    fun `本地计数_总数为两组之和_分组数正确`() {
        assertEquals(SearchCounts(total = 3, routes = 2, stops = 1), sample().countResults())
        assertEquals(SearchCounts(), emptyList<SearchResultItem>().countResults())
    }

    @Test
    fun `状态判定_初始态_无结果_整页错误_部分失败`() {
        val initial = SearchUiState()
        assertFalse(initial.hasSearched)
        assertFalse(initial.showEmpty)

        val searchedEmpty = SearchUiState(query = "不存在", results = emptyList())
        assertTrue(searchedEmpty.hasSearched)
        assertTrue(searchedEmpty.showEmpty)

        val searching = SearchUiState(query = "1", searching = true)
        assertTrue(searching.hasSearched)
        assertFalse(searching.showEmpty)

        val errored = SearchUiState(query = "1", error = TransitError.Network())
        assertFalse(errored.showEmpty)

        val partial = SearchUiState(query = "1", results = sample(), partialFailure = true)
        assertFalse(partial.showEmpty)
        assertTrue(partial.partialFailure)
        assertEquals(3, partial.counts.total)
    }

    @Test
    fun `filteredResults按filter本地过滤`() {
        val state = SearchUiState(query = "1", results = sample(), filter = SearchFilterKind.STOP)
        assertEquals(listOf(stop("s1", "中心站")), state.filteredResults)
    }

    @Test
    fun `最近浏览时间格式化_今天昨天当年跨年与null`() {
        // 固定时钟:2026-12-17 12:00 Asia/Shanghai
        val now = ZonedDateTime.of(2026, 12, 17, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

        fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
            ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(BrowsedWhen.Today("08:12"), formatBrowsedAt(at(2026, 12, 17, 8, 12), now, zone))
        assertEquals(BrowsedWhen.Yesterday("21:05"), formatBrowsedAt(at(2026, 12, 16, 21, 5), now, zone))
        assertEquals(BrowsedWhen.Date("12-15"), formatBrowsedAt(at(2026, 12, 15, 9, 0), now, zone))
        assertEquals(BrowsedWhen.Date("01-02"), formatBrowsedAt(at(2026, 1, 2, 9, 0), now, zone))
        assertEquals(BrowsedWhen.Date("2025-12-31"), formatBrowsedAt(at(2025, 12, 31, 9, 0), now, zone))
        assertEquals(null, formatBrowsedAt(null, now, zone))
    }

    @Test
    fun `最近浏览装配_只留线路站点_截断limit_带格式化时间`() {
        val now = ZonedDateTime.of(2026, 12, 17, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val todayMorning = ZonedDateTime.of(2026, 12, 17, 8, 12, 0, 0, zone).toInstant().toEpochMilli()
        val entries = listOf(
            HistoryEntry(id = 1, kind = HistoryKind.ROUTE, refId = "r1", name = "1路", browsedAt = todayMorning),
            HistoryEntry(id = 2, kind = HistoryKind.QUERY, refId = null, name = "纯查询词", browsedAt = null),
            HistoryEntry(id = 3, kind = HistoryKind.STOP, refId = "s1", name = "中心站", browsedAt = todayMorning),
        )
        val items = entries.toRecentBrowseItems(now, zone, limit = 8)

        assertEquals(2, items.size)
        assertEquals(listOf("1路", "中心站"), items.map { it.entry.name })
        assertEquals(BrowsedWhen.Today("08:12"), items[0].whenLabel)

        val truncated = (1..10).map { i ->
            HistoryEntry(
                id = i.toLong(),
                kind = HistoryKind.ROUTE,
                refId = "r$i",
                name = "第${i}路",
                browsedAt = todayMorning,
            )
        }.toRecentBrowseItems(now, zone, limit = 3)
        assertEquals(3, truncated.size)
    }
}
