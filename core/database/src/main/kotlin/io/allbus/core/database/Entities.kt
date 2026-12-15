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

/**
 * 下车提醒(设计稿「单次行程」):一程一行,跟踪一辆车,接近下车站时提醒。
 *
 * 不复用 `alert_rules`:到站规则是「同一站点长期布防」,下车提醒是「这一趟车」的
 * 单次状态机(车辆、上/下车站、提醒方式、状态、最近看到时间),两者生命周期与
 * 唯一性语义不同;合并进一张表会让大部分列对其中一种规则永远为 NULL。
 *
 * [status] 取值见 `AlightAlertStatus`;只有 `active` 的行进入跟踪。
 * [lastSeenAt] = 最近一次在线路实时里看到这辆车的时刻(epoch millis),车辆长时间
 * 从实时中消失时据此结束跟踪,避免永远占着前台服务。
 */
@Entity(tableName = "alight_alerts", indices = [Index("status")])
data class AlightAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routeId: String,
    val routeName: String,
    val directionId: String,
    /** 跟踪的车辆 id(线路实时里的 VehicleId.raw)。 */
    val vehicleId: String,
    val boardingStopId: String,
    val boardingStopName: String,
    val alightStopId: String,
    val alightStopName: String,
    /** 提醒方式:stops / time / either。 */
    val triggerMode: String,
    /** 按站数:剩余站数 ≤ 该值提醒。 */
    val stopThreshold: Int,
    /** 按时间:预计到达分钟数 ≤ 该值提醒。 */
    val minuteThreshold: Int,
    val vibrate: Boolean = true,
    val showOnLockScreen: Boolean = true,
    val createdAt: Long,
    val lastSeenAt: Long? = null,
    val status: String,
    val backendId: String? = null,
    val cityId: String? = null,
)

/**
 * 定时通勤推送任务(设计稿「定时通勤推送」):一个任务 = 一个站点 + 一组线路 + 一个时刻。
 *
 * [routes] 是 JSON 数组 `[{"id":"...","name":"..."}]`:线路列表是一组随任务整体替换的
 * 展示项,单独建关联表会让「整组替换」变成多表事务,收益不抵复杂度。
 * [lastTriggeredAt] 记录上次触发时刻(epoch millis),用于「同一天不重复推送」与
 * 「仅一次」任务触发后停用。
 */
@Entity(tableName = "commute_tasks", indices = [Index("enabled")])
data class CommuteTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stopId: String,
    val stopName: String,
    /** 线路列表(JSON);解析失败按空列表处理,不让坏行拖垮后台任务。 */
    val routes: String,
    val hour: Int,
    val minute: Int,
    /** 重复方式:daily / weekdays / once。 */
    val repeatMode: String,
    val pushArrivals: Boolean = true,
    val pushFirstLast: Boolean = true,
    val pushServiceChanges: Boolean = true,
    val enabled: Boolean = true,
    val lastTriggeredAt: Long? = null,
    val backendId: String? = null,
    val cityId: String? = null,
)
