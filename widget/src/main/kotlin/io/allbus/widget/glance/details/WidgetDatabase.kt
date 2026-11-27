package io.allbus.widget.glance.details

import android.content.Context
import io.allbus.core.database.AllBusDatabase

/**
 * 小组件进程级 Room 单例:Glance 每次渲染都 `create` + `close` 会反复打开 SQLite,
 * Worker 与渲染也各持一份。进程存活期内复用一份即可。
 */
internal object WidgetDatabase {
    @Volatile
    private var instance: AllBusDatabase? = null

    fun get(context: Context): AllBusDatabase =
        instance ?: synchronized(this) {
            instance ?: AllBusDatabase.create(context.applicationContext).also { instance = it }
        }
}
