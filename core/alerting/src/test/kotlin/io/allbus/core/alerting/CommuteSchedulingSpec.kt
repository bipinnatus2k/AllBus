package io.allbus.core.alerting

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 调度对账:WorkManager 测试库 + Robolectric(本机无模拟器)。
 * 断言的是「有启用任务时排期存在、重复对账不重复、任务没了排期被撤销」。
 */
@RunWith(RobolectricTestRunner::class)
class CommuteSchedulingSpec {

    private lateinit var context: Context
    private val zone = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    private fun task(
        hour: Int = 9,
        minute: Int = 0,
        repeat: CommuteRepeat = CommuteRepeat.DAILY,
        enabled: Boolean = true,
        lastTriggeredAtMs: Long? = null,
    ) = CommuteTask(
        id = 1,
        stopId = "s-1",
        stopName = "科技园总站",
        routes = listOf(CommuteRoute("r-1", "B737")),
        hour = hour,
        minute = minute,
        repeat = repeat,
        enabled = enabled,
        lastTriggeredAtMs = lastTriggeredAtMs,
    )

    private suspend fun infos(): List<WorkInfo> = withContext(Dispatchers.IO) {
        WorkManager.getInstance(context).getWorkInfosByTag(CommutePushWorker.TAG).get()
    }

    private suspend fun enqueued(): List<WorkInfo> = infos().filter { it.state == WorkInfo.State.ENQUEUED }

    @Test
    fun `启用任务_排期存在且带任务标识`() = runTest {
        val now = Instant.parse("2026-12-16T00:00:00Z")

        CommutePushWorker.reconcile(context, listOf(task()), now, zone)

        val pending = enqueued()
        assertEquals(1, pending.size)
        assertTrue(pending.single().tags.contains("commute-task-1"))
    }

    @Test
    fun `重复对账_不会重复排期`() = runTest {
        val now = Instant.parse("2026-12-16T00:00:00Z")

        CommutePushWorker.reconcile(context, listOf(task()), now, zone)
        CommutePushWorker.reconcile(context, listOf(task()), now, zone)

        assertEquals(1, enqueued().size)
    }

    @Test
    fun `任务全部结束_排期被撤销`() = runTest {
        val now = Instant.parse("2026-12-16T00:00:00Z")
        CommutePushWorker.reconcile(context, listOf(task()), now, zone)

        CommutePushWorker.reconcile(context, emptyList(), now, zone)

        assertTrue(enqueued().isEmpty())
        assertEquals(WorkInfo.State.CANCELLED, infos().single().state)
    }

    @Test
    fun `任务停用_不排期`() = runTest {
        val now = Instant.parse("2026-12-16T00:00:00Z")

        CommutePushWorker.reconcile(context, listOf(task(enabled = false)), now, zone)

        assertTrue(enqueued().isEmpty())
    }

    @Test
    fun `仅一次且已触发_不排期`() = runTest {
        val now = Instant.parse("2026-12-16T00:00:00Z")
        val once = task(repeat = CommuteRepeat.ONCE, lastTriggeredAtMs = now.toEpochMilli())

        CommutePushWorker.reconcile(context, listOf(once), now, zone)

        assertTrue(enqueued().isEmpty())
    }

    @Test
    fun `修改时间_旧排期被替换`() = runTest {
        val now = Instant.parse("2026-12-16T00:00:00Z")
        CommutePushWorker.reconcile(context, listOf(task(hour = 9)), now, zone)

        CommutePushWorker.reconcile(context, listOf(task(hour = 10)), now, zone)

        assertEquals("同一任务只应保留一份有效排期", 1, enqueued().size)
    }

    @Test
    fun `已到点未执行_对账不取消本次排期`() = runTest {
        // 上海时间 08:00 排 09:00;App 在 09:05 启动(本次推送还没执行)
        val before = Instant.parse("2026-12-16T00:00:00Z")
        CommutePushWorker.reconcile(context, listOf(task(hour = 9)), before, zone)

        CommutePushWorker.reconcile(
            context,
            listOf(task(hour = 9)),
            Instant.parse("2026-12-16T01:05:00Z"),
            zone,
        )

        val pending = enqueued()
        assertEquals("已到点的这次推送不能被当成过期任务取消", 1, pending.size)
        val todayAtNine = Instant.parse("2026-12-16T01:00:00Z").toEpochMilli()
        assertEquals(
            "应保留今天 09:00 的那份排期",
            setOf("commute-push", "commute-task-1", "commute-trigger-$todayAtNine"),
            pending.single().tags.filterNot { it == CommutePushWorker::class.java.name }.toSet(),
        )
    }
}
