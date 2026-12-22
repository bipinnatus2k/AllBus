package io.allbus.feature.settings

import io.allbus.core.alerting.AlightAlert
import io.allbus.core.alerting.AlightAlertStatus
import io.allbus.core.alerting.AlightTriggerMode
import io.allbus.core.alerting.CommuteRepeat
import io.allbus.core.alerting.CommuteTask
import io.allbus.core.datastore.QuietHours
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

// 设置页新结构与通知设置页的纯逻辑(无 Android 依赖,可单测)。
//
// 后续工单链接:
// - 下车提醒状态行(提前 N 站/分钟):工单 13 已落地真屏,状态来源为
//   `AlightAlertRepository.active()` 的首条(最新 ACTIVE)有效提醒;
// - 定时通勤推送状态行(工作日 08:00):工单 14 已完成通勤任务页,状态来源为
//   `CommuteTaskRepository.enabled()` 的首条启用任务。

// ── 环境读取接缝 ────────────────────────────────────────────────────────────────
// 设置页把「外观与地图 / 通知 / 数据与隐私」的状态做成纯函数入参,
// 而不是在 Composable 里直读 DataStore:这样 JVM 单测与截图金标准
// 都能直接喂固定值,不必起 Activity / DataStore。

/** 外观与地图分组状态(设置页右侧文案与外观页共享同一份来源)。 */
data class AppearancePrefs(
    val backgroundMode: io.allbus.core.model.BackgroundMode = io.allbus.core.model.BackgroundMode.AUTO,
    val themeColor: io.allbus.core.model.ThemeColor = io.allbus.core.model.ThemeColor.BLUE,
    val ambienceStrength: Int = 50,
    val showMapEnabled: Boolean = false,
    val followDayNightEnabled: Boolean = true,
)

/** 通知分组状态:三开关 + 提前量 + 免打扰 + 提醒声音(通知设置页全量状态)。 */
data class NotificationPrefs(
    val arrivalAlertsEnabled: Boolean = true,
    val operationalAlertsEnabled: Boolean = true,
    val serviceAlertsEnabled: Boolean = false,
    val alertLeadStops: Int = 2,
    val alertLeadMinutes: Int = 1,
    val quietHours: QuietHours = QuietHours(),
    val reminderSound: String = io.allbus.core.datastore.DEFAULT_REMINDER_SOUND,
)

// ── 提前提醒联动(方案 §3.3 S5)─────────────────────────────────────────────────

/**
 * 「提前提醒」行使能:到站提醒关闭时整行置灰并保留当前值(不能改、不能清空)。
 * S5 定稿联动,做成纯函数供单测与界面共用。
 */
fun leadStopsRowEnabled(arrivalAlertsEnabled: Boolean): Boolean = arrivalAlertsEnabled

/** 通知设置页「N 项开启」计数:三全局开关中开启的个数(设置页通知分组右侧文案)。 */
fun enabledNotificationCount(prefs: NotificationPrefs): Int =
    listOf(prefs.arrivalAlertsEnabled, prefs.operationalAlertsEnabled, prefs.serviceAlertsEnabled)
        .count { it }

// ── 免打扰时段格式化 ────────────────────────────────────────────────────────────

/** 当日分钟数 → `HH:MM`(补零,不做时区换算;越界值先截断到 0..1439)。 */
fun formatMinuteOfDay(minuteOfDay: Int): String {
    val m = minuteOfDay.coerceIn(0, 1439)
    return String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60)
}

/** 免打扰时段整行值:`23:00 – 07:00`(半角连字符两侧各一空格,与设计稿一致)。 */
fun formatQuietHoursRange(hours: QuietHours): String =
    "${formatMinuteOfDay(hours.startMinuteOfDay)} – ${formatMinuteOfDay(hours.endMinuteOfDay)}"

// ── 下车提醒摘要 ────────────────────────────────────────────────────────────────

/** 设置页下车提醒行的结构化摘要(最新一条 ACTIVE 的方式与阈值;文案由界面资源拼)。 */
data class AlightAlertSummary(
    val mode: AlightTriggerMode,
    val stopThreshold: Int,
    val minuteThreshold: Int,
)

/**
 * 下车提醒状态行摘要:只有 ACTIVE 才展示当前方式/阈值;
 * 无 ACTIVE(无提醒或仅历史/已提醒/已结束)返回 null,由界面走「未开启」文案。
 */
fun alightAlertSummary(alert: AlightAlert?): AlightAlertSummary? {
    val active = alert?.takeIf { it.status == AlightAlertStatus.ACTIVE } ?: return null
    return AlightAlertSummary(
        mode = active.mode,
        stopThreshold = active.stopThreshold,
        minuteThreshold = active.minuteThreshold,
    )
}

// ── 通勤摘要 ────────────────────────────────────────────────────────────────────

/** 通勤摘要的结构化取值:时刻 `HH:MM` + 重复方式(文案由界面用资源拼,不写死语言)。 */
data class CommuteSummary(val time: String, val repeat: CommuteRepeat)

/**
 * 定时通勤推送状态行摘要:首条启用任务 → `HH:MM` + 重复方式;
 * 无启用任务(或未启用)返回 null,由界面走「未创建」文案。
 */
fun commuteSummary(task: CommuteTask?): CommuteSummary? {
    val t = task?.takeIf { it.enabled } ?: return null
    return CommuteSummary(
        time = String.format(Locale.ROOT, "%02d:%02d", t.hour, t.minute),
        repeat = t.repeat,
    )
}

// ── 缓存大小 ────────────────────────────────────────────────────────────────────

/** 缓存大小格式化:字节 / KB / MB / GB;MB 整数去 `.0`(128 MB),其余保留一位小数。 */
fun formatCacheSize(bytes: Long): String = when {
    bytes < 0L -> "0 B"
    bytes < 1_000L -> "$bytes B"
    bytes < 1_000_000L -> "${(bytes / 1_000.0).roundToInt()} KB"
    bytes < 1_000_000_000L -> "${formatOneDecimal(bytes / 1_000_000.0)} MB"
    else -> String.format(Locale.ROOT, "%.1f GB", bytes / 1_000_000_000.0)
}

/** 保留一位小数,整数去掉尾随 `.0`。 */
private fun formatOneDecimal(value: Double): String =
    String.format(Locale.ROOT, "%.1f", value).removeSuffix(".0")

/** 递归统计目录大小;读不到的条目按 0 计,不抛异常(调用方需在 IO 线程执行)。 */
fun directorySizeBytes(dir: File): Long {
    if (!dir.exists()) return 0L
    return try {
        dir.walkTopDown().sumOf { runCatching { it.length() }.getOrDefault(0L) }
    } catch (_: Exception) {
        0L
    }
}

/**
 * 清除缓存:递归删除 [cacheDir] 下全部内容,失败吞掉不崩溃(跳过正在使用的目录)。
 * 返回清理后剩余大小(通常 0);删除在 IO 线程完成。
 */
fun clearCacheDirectory(cacheDir: File): Long {
    try {
        cacheDir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    } catch (_: Exception) {
        // 缓存清理失败不影响设置页其余功能:剩余大小由调用方重新测量展示。
    }
    return directorySizeBytes(cacheDir)
}
