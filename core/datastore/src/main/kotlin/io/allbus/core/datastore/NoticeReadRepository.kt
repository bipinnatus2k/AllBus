package io.allbus.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.allbus.core.model.Notice
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.noticeReadDataStore: DataStore<Preferences> by preferencesDataStore("notice_reads")

/**
 * 公告已读状态(docs/v3-design-alignment-plan.md §3.4 N1):按公告 id 记录本地已读集合。
 *
 * **存储选择**:公告列表来自后端分页,本地没有公告表;只为「已读」这一份状态单开一张 Room 表
 * 会牵动数据库版本与迁移(数据层另一工单正在占用版本号 5→6),而 DataStore 已承担同类
 * 轻量状态(SettingsStore)。因此用独立的 Preferences DataStore 文件,按 `id → 已读时刻` 存一份
 * JSON,读写不触碰数据库,也不需要迁移。
 *
 * **上限**:已读集合只增不减会无限膨胀(远端公告 id 不会复用)。这里保留最近 [maxEntries]
 * 条(默认 1000,按 `readAt` 新者优先),超出的最旧记录被清掉——代价是被清掉的公告在界面上
 * 重新显示为未读,对跨越上千条公告的历史阅读可接受;上限保证文件大小有界。
 */
class NoticeReadRepository(
    private val dataStore: DataStore<Preferences>,
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** 保留的已读条目上限;必须为正。 */
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {

    constructor(context: Context) : this(context.noticeReadDataStore)

    init {
        require(maxEntries > 0) { "maxEntries 必须为正数: $maxEntries" }
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val readStateKey = stringPreferencesKey(KEY_READ_STATE)

    /** 读失败(损坏/不可读)降级为空集合:公告页按「全部未读」显示,不崩溃。 */
    private val safeData: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    /** 已读公告 id 集合;界面持续观察以刷新未读角标与分组。 */
    fun readIds(): Flow<Set<String>> =
        safeData.map { prefs -> decode(prefs[readStateKey]).readAt.keys.toSet() }

    /** 标记单条公告已读。 */
    suspend fun markRead(id: String) = markRead(listOf(id))

    /** 把一组公告标记为已读;空白 id 忽略,重复 id 只记一次。 */
    suspend fun markRead(ids: Collection<String>) {
        val clean = ids.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            val readAt = decode(prefs[readStateKey]).readAt.toMutableMap()
            val now = clock()
            clean.forEach { readAt[it] = now }
            prefs[readStateKey] = encode(trim(readAt))
        }
    }

    /**
     * 一键已读:把传入的公告全部标记为已读。
     *
     * 本地没有公告库,无法枚举远端全量,因此「全部」= 调用方传入的当前公告列表
     * (公告页已加载的全部页);不在此列表中的公告保持未读。
     */
    suspend fun markAllRead(notices: Collection<Notice>) =
        markRead(notices.map { it.id })

    /** 保留 [maxEntries] 条最近已读;同批写入的时刻相同,超出部分按 id 稳定排序后截断。 */
    private fun trim(readAt: Map<String, Long>): NoticeReadState {
        if (readAt.size <= maxEntries) return NoticeReadState(readAt)
        val kept = readAt.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .take(maxEntries)
            .associate { it.key to it.value }
        return NoticeReadState(kept)
    }

    private fun decode(raw: String?): NoticeReadState =
        raw?.let { runCatching { json.decodeFromString(NoticeReadState.serializer(), it) }.getOrNull() }
            ?: NoticeReadState()

    private fun encode(state: NoticeReadState): String =
        json.encodeToString(NoticeReadState.serializer(), state)

    private companion object {
        const val KEY_READ_STATE = "notice_read_state"
        const val DEFAULT_MAX_ENTRIES = 1000
    }
}

/** 持久化形态:公告 id → 首次/最近标记已读的时刻(epoch millis)。 */
@Serializable
private data class NoticeReadState(val readAt: Map<String, Long> = emptyMap())
