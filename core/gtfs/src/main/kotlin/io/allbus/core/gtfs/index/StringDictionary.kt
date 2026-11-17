package io.allbus.core.gtfs.index

/**
 * 字符串字典(docs/gtfs-native.md §17 L1):全部 id/名称单份 UTF-8 存于单个增长 arena,
 * 引用一律 Int;重复 id(stop_id 在 stop_times 数百万次重复)只存一份、比较走 Int。
 * 非线程安全(摄入单线程封闭)。
 */
class StringDictionary {

    private var arena = ByteArray(64 * 1024)
    private var arenaSize = 0
    private val offsets = ArrayList<Int>(1024) // ref → 起始 offset;末尾哨兵在 decode 时用 arenaSize
    private val map = HashMap<String, Int>(1024)

    /** 已存在 → 既有 ref;新字符串 → 追加 arena。 */
    fun intern(s: String): Int {
        map[s]?.let { return it }
        val ref = offsets.size
        val bytes = s.toByteArray(Charsets.UTF_8)
        ensure(arenaSize + bytes.size)
        System.arraycopy(bytes, 0, arena, arenaSize, bytes.size)
        offsets.add(arenaSize)
        arenaSize += bytes.size
        map[s] = ref
        return ref
    }

    operator fun get(ref: Int): String {
        val start = offsets[ref]
        val end = if (ref + 1 < offsets.size) offsets[ref + 1] else arenaSize
        return String(arena, start, end - start, Charsets.UTF_8)
    }

    fun size(): Int = offsets.size

    /** 索引内存估算(守卫用,docs/gtfs-native.md §17):arena + 偏移表 + 哈希表。 */
    fun estimatedBytes(): Long = arenaSize.toLong() + offsets.size * 8L + map.size * 64L

    private fun ensure(needed: Int) {
        if (needed > arena.size) {
            var cap = arena.size
            while (cap < needed) cap *= 2
            arena = arena.copyOf(cap)
        }
    }
}

/** 可增长 Int 数组:行/段积累用,避免装箱(docs/gtfs-native.md §17 L1)。 */
internal class IntList(initial: Int = 16) {
    private var data = IntArray(initial)
    var size = 0
        private set

    fun add(v: Int) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    fun get(i: Int): Int = data[i]

    fun toArray(): IntArray = data.copyOf(size)
}
