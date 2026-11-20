package io.allbus.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 搜索关键词历史(搜索页)。 */
@Entity(tableName = "search_history", indices = [Index("ts")])
data class SearchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, // "route" | "stop" | "query"
    val refId: String?, // RouteId/StopId raw / query text for query kind
    val name: String,
    val ts: Long,
)

/** 浏览过的站点/路线历史(主页)。线路行可携带退出详情时的站点/方向,供历史行实时到站参照(v4)。 */
@Entity(tableName = "browse_history", indices = [Index("ts")])
data class BrowseHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, // "route" | "stop"
    val refId: String,
    val name: String,
    val ts: Long,
    val refStopId: String? = null, // 退出线路详情时选中的站点(StopId raw)
    val refDirectionId: String? = null, // 退出线路详情时的方向(DirectionId raw)
)

/** 收藏:线路或站点。线路收藏可携带收藏时页面所在站点/方向,供主页实时到站参照(v3)。 */
@Entity(tableName = "favorites", indices = [Index("ts")])
data class FavoriteEntity(
    @PrimaryKey val key: String, // "route:<id>" | "stop:<id>"
    val type: String, // "route" | "stop"
    val refId: String,
    val name: String,
    val ts: Long,
    val refStopId: String? = null, // 收藏线路时页面当前站点(StopId raw)
    val refDirectionId: String? = null, // 收藏线路时页面当前方向(DirectionId raw)
)

/** 小组件钉选站点。 */
@Entity(tableName = "widget_pin")
data class WidgetPinEntity(
    @PrimaryKey val appWidgetId: Int,
    val stopId: String,
    val routeId: String?,
    val directionId: String?,
)

/** 到站提醒规则(docs/architecture.md §10)。 */
@Entity(tableName = "alert_rules")
data class AlertRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stopId: String,
    val routeId: String?,
    val leadMinutes: Int,
    val enabled: Boolean = true,
    /** 防重复通知:最近一次已提醒的车辆 id。 */
    val lastNotifiedVehicleId: String? = null,
)

/** 到站缓存(widget/提醒共享,demo/reference 无网时展示最后数据)。 */
@Entity(tableName = "arrival_cache")
data class ArrivalCacheEntity(
    @PrimaryKey val stopKey: String, // "<stopId>:<routeId?>"
    val json: String,
    val fetchedAt: Long,
)
