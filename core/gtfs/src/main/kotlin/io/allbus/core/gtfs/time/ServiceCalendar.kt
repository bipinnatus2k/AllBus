package io.allbus.core.gtfs.time

import java.time.LocalDate

/**
 * 服务日历(docs/gtfs-native.md §17 L5):周掩码+日期范围+calendar_dates 例外。
 * build() 时为每个 service_id 预计算窗口内每日 bitset(一年 ≈ 6 long),查询 O(1)。
 * 服务按声明顺序获得稠密 Int 索引([indexOf]);索引器用它走 Int 键快路径。
 */
class ServiceCalendar private constructor(
    private val windowStart: LocalDate,
    private val windowBits: Map<String, LongArray>,
    private val idToIdx: Map<String, Int>,
    private val orderedIds: List<String>,
) {

    /** 稠密索引 → bitset:查询热路径免 List 下标 + String 哈希。 */
    private val bitsByDenseIdx: Array<LongArray?> = orderedIds.map { windowBits[it] }.toTypedArray()

    /** 该服务在 [date] 是否运行;未知服务/窗口外 → false。 */
    fun operates(serviceId: String, date: LocalDate): Boolean {
        val bits = windowBits[serviceId] ?: return false
        return operatesBits(bits, date)
    }

    /** Int 索引快路径(ingest 分配,见 [indexOf]);未知索引 → false。 */
    fun operates(serviceIdx: Int, date: LocalDate): Boolean {
        if (serviceIdx < 0 || serviceIdx >= bitsByDenseIdx.size) return false
        val bits = bitsByDenseIdx[serviceIdx] ?: return false
        return operatesBits(bits, date)
    }

    /** service_id → 稠密索引(build 声明序);未知 → -1。 */
    fun indexOf(serviceId: String): Int = idToIdx[serviceId] ?: -1

    // ── 快照访问器(仅 SnapshotCodec 使用,模块内部) ──

    internal fun windowStartEpochDay(): Long = windowStart.toEpochDay()

    internal fun orderedServiceIds(): List<String> = orderedIds

    internal fun bitsFor(serviceId: String): LongArray? = windowBits[serviceId]

    private fun operatesBits(bits: LongArray, date: LocalDate): Boolean {
        val idx = date.toEpochDay() - windowStart.toEpochDay()
        if (idx < 0) return false
        val i = idx.toInt()
        if (i >= bits.size * 64) return false
        return (bits[i ushr 6] and (1L shl (i and 63))) != 0L
    }

    class Builder {
        private var windowStart: LocalDate? = null
        private var windowEnd: LocalDate? = null
        private val services = LinkedHashMap<String, ServiceSpec>()
        private val exceptions = ArrayList<Triple<String, LocalDate, Boolean>>()

        private class ServiceSpec(
            val mask: Int, // bit0=Monday .. bit6=Sunday
            val start: LocalDate,
            val end: LocalDate,
        )

        fun addService(
            id: String,
            monday: Boolean,
            tuesday: Boolean,
            wednesday: Boolean,
            thursday: Boolean,
            friday: Boolean,
            saturday: Boolean,
            sunday: Boolean,
            start: LocalDate,
            end: LocalDate,
        ) = apply {
            var mask = 0
            if (monday) mask = mask or (1 shl 0)
            if (tuesday) mask = mask or (1 shl 1)
            if (wednesday) mask = mask or (1 shl 2)
            if (thursday) mask = mask or (1 shl 3)
            if (friday) mask = mask or (1 shl 4)
            if (saturday) mask = mask or (1 shl 5)
            if (sunday) mask = mask or (1 shl 6)
            services[id] = ServiceSpec(mask, start, end)
            windowStart = minOf(windowStart ?: start, start)
            windowEnd = maxOf(windowEnd ?: end, end)
        }

        /** calendar_dates 例外:added=true 加开(范围外亦可),false 停运。 */
        fun addException(id: String, date: LocalDate, added: Boolean) = apply {
            exceptions.add(Triple(id, date, added))
            if (added) {
                windowStart = minOf(windowStart ?: date, date)
                windowEnd = maxOf(windowEnd ?: date, date)
            }
        }

        fun build(): ServiceCalendar {
            val start = windowStart ?: return ServiceCalendar(LocalDate.EPOCH, emptyMap(), emptyMap(), emptyList())
            val end = windowEnd ?: return ServiceCalendar(LocalDate.EPOCH, emptyMap(), emptyMap(), emptyList())
            val days = (end.toEpochDay() - start.toEpochDay() + 1).toInt().coerceAtLeast(1)
            val words = (days + 63) ushr 6
            val bits = LinkedHashMap<String, LongArray>()
            for ((id, spec) in services) {
                val arr = LongArray(words)
                var date = spec.start
                while (!date.isAfter(spec.end)) {
                    if (spec.mask and dayMask(date) != 0) {
                        val i = (date.toEpochDay() - start.toEpochDay()).toInt()
                        arr[i ushr 6] = arr[i ushr 6] or (1L shl (i and 63))
                    }
                    date = date.plusDays(1)
                }
                bits[id] = arr
            }
            // GTFS 允许只有 calendar_dates.txt(无 calendar.txt):加开日期即该服务的全部运行日
            val orderedIds = services.keys.toMutableList()
            for ((id, date, added) in exceptions) {
                var arr = bits[id]
                if (arr == null) {
                    if (!added) continue
                    arr = LongArray(words)
                    bits[id] = arr
                    orderedIds.add(id)
                }
                val i = (date.toEpochDay() - start.toEpochDay()).toInt()
                if (i < 0 || i >= words * 64) continue
                if (added) {
                    arr[i ushr 6] = arr[i ushr 6] or (1L shl (i and 63))
                } else {
                    arr[i ushr 6] = arr[i ushr 6] and (1L shl (i and 63)).inv()
                }
            }
            val idToIdx = orderedIds.withIndex().associate { (i, id) -> id to i }
            return ServiceCalendar(start, bits, idToIdx, orderedIds)
        }

        private fun dayMask(date: LocalDate): Int = when (date.dayOfWeek.value) {
            java.time.DayOfWeek.MONDAY.value -> 1 shl 0
            java.time.DayOfWeek.TUESDAY.value -> 1 shl 1
            java.time.DayOfWeek.WEDNESDAY.value -> 1 shl 2
            java.time.DayOfWeek.THURSDAY.value -> 1 shl 3
            java.time.DayOfWeek.FRIDAY.value -> 1 shl 4
            java.time.DayOfWeek.SATURDAY.value -> 1 shl 5
            else -> 1 shl 6
        }
    }

    companion object {
        fun builder(): Builder = Builder()

        /** 快照恢复工厂:bitset 原样重建(内存映像,不做逐日重算)。 */
        internal fun fromSnapshot(
            windowStart: LocalDate,
            orderedIds: List<String>,
            bits: Map<String, LongArray>,
        ): ServiceCalendar = ServiceCalendar(
            windowStart,
            bits,
            orderedIds.withIndex().associate { (i, id) -> id to i },
            orderedIds,
        )
    }
}
