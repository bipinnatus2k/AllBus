package io.allbus.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * 数据来源站点(docs/multi-backend.md §10.1):`backendId`/`cityId` 两列都可 NULL = 旧行(无出处)。
 * `backendId` 非空而 `cityId` 空 = 单城市后端;两者都空 = P1 之前写入的旧行,
 * 读取时解析到主站点(不变量 A:显式引用永远能解析)。
 */

/** 搜索关键词历史(搜索页)。 */
@Entity(tableName = "search_history", indices = [Index("ts")])
data class SearchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, // "route" | "stop" | "query"
    val refId: String?, // RouteId/StopId raw / query text for query kind
    val name: String,
    val ts: Long,
    val backendId: String? = null,
    val cityId: String? = null,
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
    val backendId: String? = null,
    val cityId: String? = null,
)

/**
 * 收藏:线路或站点。线路收藏可携带收藏时页面所在站点/方向,供主页实时到站参照(v3)。
 *
 * 主键 `key` 单格式(见 `FavoriteRepository.favoriteKey`):`<type>:<siteToken>:<refId>`,
 * siteToken = `<backendId>/<cityId?>` 或空串(旧行/未指定站点)。
 */
@Entity(tableName = "favorites", indices = [Index("ts")])
data class FavoriteEntity(
    @PrimaryKey val key: String,
    val type: String, // "route" | "stop"
    val refId: String,
    val name: String,
    val ts: Long,
    val refStopId: String? = null, // 收藏线路时页面当前站点(StopId raw)
    val refDirectionId: String? = null, // 收藏线路时页面当前方向(DirectionId raw)
    val backendId: String? = null,
    val cityId: String? = null,
)

/** 小组件钉选站点。 */
@Entity(tableName = "widget_pin")
data class WidgetPinEntity(
    @PrimaryKey val appWidgetId: Int,
    val stopId: String,
    val routeId: String?,
    val directionId: String?,
    val backendId: String? = null,
    val cityId: String? = null,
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
    val backendId: String? = null,
    val cityId: String? = null,
)

/**
 * 到站缓存(小组件专用,工单 13):demo/reference 无网时展示最后数据。
 * 提醒侧从不读这张表(旧注释「widget/提醒共享」是错的)。
 * [stopKey] 含站点段:`<siteToken>:<stopId>:<routeId?>`,同站不同后端不互相覆盖。
 */
@Entity(tableName = "arrival_cache")
data class ArrivalCacheEntity(
    @PrimaryKey val stopKey: String,
    val json: String,
    val fetchedAt: Long,
)
