package io.allbus.core.alerting

import io.allbus.core.database.CommuteTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 领域类型 ↔ 数据库列的映射契约:列里存枚举的小写名(DAO 的 `status = 'active'` 依赖它),
 * 线路列表是 JSON。这里不碰 Room,只保证映射本身不会漂移。
 */
class AlertStorageMappingSpec {

    @Test
    fun `下车提醒_枚举以小写落库并能还原`() {
        val alert = AlightAlert(
            id = 7,
            routeId = "r-1",
            routeName = "B737",
            directionId = "d-1",
            vehicleId = "v-1",
            boardingStopId = "s-board",
            boardingStopName = "科技园总站",
            alightStopId = "s-alight",
            alightStopName = "深大地铁站",
            mode = AlightTriggerMode.EITHER,
            stopThreshold = 2,
            minuteThreshold = 3,
            vibrate = false,
            showOnLockScreen = false,
            createdAtMs = 100L,
            lastSeenAtMs = 200L,
            status = AlightAlertStatus.TRIGGERED,
        )

        val entity = alert.toEntity()

        assertEquals("either", entity.triggerMode)
        assertEquals("triggered", entity.status)
        assertEquals(alert, entity.toAlert())
    }

    @Test
    fun `通勤任务_线路列表以JSON落库并能还原`() {
        val task = CommuteTask(
            id = 3,
            stopId = "s-1",
            stopName = "科技园总站",
            routes = listOf(CommuteRoute("r-1", "B737"), CommuteRoute("r-2", "M123")),
            hour = 8,
            minute = 30,
            repeat = CommuteRepeat.WEEKDAYS,
            pushArrivals = true,
            pushFirstLast = false,
            pushServiceChanges = true,
            enabled = true,
            lastTriggeredAtMs = 123L,
        )

        val entity = task.toEntity()

        assertEquals("weekdays", entity.repeatMode)
        assertEquals(task, entity.toTask())
    }

    @Test
    fun `线路列表损坏时按空列表降级_不抛异常`() {
        val entity = CommuteTaskEntity(
            id = 3,
            stopId = "s-1",
            stopName = "科技园总站",
            routes = "not-json",
            hour = 8,
            minute = 30,
            repeatMode = "daily",
        )

        assertEquals(emptyList<CommuteRoute>(), entity.toTask().routes)
    }
}
