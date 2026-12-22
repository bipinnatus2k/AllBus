package io.allbus.feature.alert

import io.allbus.core.alerting.CommuteRepeat
import io.allbus.core.alerting.CommuteRoute
import io.allbus.core.alerting.CommuteTask
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 工单 14 纯逻辑:时间格式化、新建默认值、站点/线路校验、收藏拆分、编辑保留触发状态。 */
class CommuteLogicSpec {

    @Test
    fun `时间格式化补零`() {
        assertEquals("08:00", formatCommuteTime(8, 0))
        assertEquals("07:30", formatCommuteTime(7, 30))
        assertEquals("23:59", formatCommuteTime(23, 59))
        assertEquals("00:00", formatCommuteTime(0, 0))
        // 越界截断,不抛异常
        assertEquals("23:59", formatCommuteTime(24, 60))
    }

    @Test
    fun `新建默认值`() {
        val draft = CommuteTaskDraft.create()
        assertEquals(8, draft.hour)
        assertEquals(0, draft.minute)
        assertEquals(CommuteRepeat.WEEKDAYS, draft.repeat)
        assertTrue(draft.enabled)
        assertTrue(draft.pushArrivals)
        assertTrue(draft.pushFirstLast)
        assertTrue(draft.pushServiceChanges)
        assertEquals(0L, draft.id)
        assertEquals(null, draft.lastTriggeredAtMs)
        assertFalse(draft.canSave)
    }

    @Test
    fun `校验站点与线路必填`() {
        val base = CommuteTaskDraft.create()
        assertFalse(base.canSave)
        assertFalse(base.copy(stopId = "s1", stopName = "科技园②站").canSave)
        assertFalse(base.copy(routes = listOf(CommuteRoute("r1", "B737"))).canSave)
        assertFalse(
            base.copy(
                stopId = " ",
                stopName = "科技园②站",
                routes = listOf(CommuteRoute("r1", "B737")),
            ).canSave,
        )
        assertTrue(
            base.copy(
                stopId = "s1",
                stopName = "科技园②站",
                routes = listOf(CommuteRoute("r1", "B737")),
            ).canSave,
        )
    }

    @Test
    fun `编辑保留 lastTriggeredAtMs 与 id`() {
        val task = CommuteTask(
            id = 42,
            stopId = "s1",
            stopName = "科技园②站",
            routes = listOf(CommuteRoute("r1", "B737")),
            hour = 7,
            minute = 45,
            repeat = CommuteRepeat.DAILY,
            pushArrivals = false,
            pushFirstLast = true,
            pushServiceChanges = false,
            enabled = false,
            lastTriggeredAtMs = 1_700_000_000_000L,
        )
        val draft = CommuteTaskDraft.fromTask(task)
        assertEquals(42L, draft.id)
        assertEquals(1_700_000_000_000L, draft.lastTriggeredAtMs)
        assertEquals(7, draft.hour)
        assertEquals(45, draft.minute)
        assertEquals(CommuteRepeat.DAILY, draft.repeat)
        assertFalse(draft.pushArrivals)
        assertFalse(draft.pushServiceChanges)
        // 改时间后往返仍不重置触发状态
        val edited = draft.copy(hour = 9)
        assertEquals(task.copy(hour = 9), edited.toTask())
    }

    @Test
    fun `收藏拆分站点与线路`() {
        val entries = listOf(
            FavoriteEntry(type = FavoriteKind.STOP, refId = "s1", name = "科技园②站"),
            FavoriteEntry(type = FavoriteKind.ROUTE, refId = "r1", name = "B737"),
            FavoriteEntry(type = FavoriteKind.ROUTE, refId = "r2", name = "M245"),
        )
        assertEquals(listOf("s1"), favoritesToCommuteStops(entries).map { it.refId })
        assertEquals(
            listOf(CommuteRoute("r1", "B737"), CommuteRoute("r2", "M245")),
            favoritesToCommuteRoutes(entries),
        )
        assertTrue(favoritesToCommuteStops(emptyList()).isEmpty())
        assertTrue(favoritesToCommuteRoutes(emptyList()).isEmpty())
    }

    @Test
    fun `草稿站点为空时自动绑定首个收藏站点`() {
        val stops = listOf(
            FavoriteEntry(type = FavoriteKind.STOP, refId = "s1", name = "科技园②站"),
            FavoriteEntry(type = FavoriteKind.STOP, refId = "s2", name = "深大地铁站"),
        )
        val bound = CommuteTaskDraft.create().bindDefaultStop(stops)
        assertEquals("s1", bound.stopId)
        assertEquals("科技园②站", bound.stopName)
        // 已有站点不被覆盖
        val existing = bound.copy(stopId = "s2", stopName = "深大地铁站")
        assertEquals(existing, existing.bindDefaultStop(stops))
        // 无收藏站点保持空,由界面保留校验
        val empty = CommuteTaskDraft.create().bindDefaultStop(emptyList())
        assertEquals(null, empty.stopId)
        assertEquals(null, empty.stopName)
        assertFalse(empty.canSave)
    }

    @Test
    fun `重复标签资源齐全`() {
        assertEquals(R.string.commute_repeat_daily, commuteRepeatLabelRes(CommuteRepeat.DAILY))
        assertEquals(R.string.commute_repeat_weekdays, commuteRepeatLabelRes(CommuteRepeat.WEEKDAYS))
        assertEquals(R.string.commute_repeat_once, commuteRepeatLabelRes(CommuteRepeat.ONCE))
        assertEquals(
            listOf(CommuteRepeat.DAILY, CommuteRepeat.WEEKDAYS, CommuteRepeat.ONCE),
            CommuteRepeatOrder,
        )
    }
}
