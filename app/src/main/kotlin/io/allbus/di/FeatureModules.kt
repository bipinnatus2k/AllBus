package io.allbus.di

import io.allbus.core.data.SiteId
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.feature.alert.AlightAlertArgs
import io.allbus.feature.alert.AlightAlertViewModel
import io.allbus.feature.alert.CommuteTaskEditViewModel
import io.allbus.feature.alert.CommuteTasksViewModel
import io.allbus.feature.home.FavoriteDetailViewModel
import io.allbus.feature.home.HistoryDetailViewModel
import io.allbus.feature.home.HomePanelPreview
import io.allbus.feature.home.HomeViewModel
import io.allbus.feature.home.NearbyStopDetailViewModel
import io.allbus.feature.map.NearbyMapViewModel
import io.allbus.feature.map.RouteMapViewModel
import io.allbus.feature.map.StationMapViewModel
import io.allbus.feature.notices.NoticeCache
import io.allbus.feature.notices.NoticeDetailViewModel
import io.allbus.feature.notices.NoticesViewModel
import io.allbus.feature.routedetail.RouteDetailViewModel
import io.allbus.feature.search.SearchViewModel
import io.allbus.feature.settings.ProfileViewModel
import io.allbus.feature.settings.SettingsViewModel
import io.allbus.feature.settings.WifiOnlyDownloadStore
import io.allbus.feature.stationdetail.StationDetailViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** feature ViewModels(MochiNavHost 每页提供独立 ViewModelStore;详情页路由参数经 parametersOf 注入)。 */
val featureModules = module {
    // 主页预览快照(跨目的地的过渡首帧种子):主页 VM 记录,三张详情页 VM 读取
    single { HomePanelPreview() }
    viewModel { HomeViewModel(get(), get(), get(), get(), get(), get(), cityDirectories = get()) }
    viewModel { FavoriteDetailViewModel(get(), get(), get()) }
    viewModel { HistoryDetailViewModel(get(), get(), get()) }
    viewModel { NearbyStopDetailViewModel(get(), get(), get(), get()) }
    viewModel { SearchViewModel(get(), get()) }
    viewModel { (routeId: String, backendId: String?, cityId: String?) ->
        RouteDetailViewModel(
            transit = get(),
            history = get(),
            favorites = get(),
            routeId = RouteId(routeId),
            site = SiteId.of(backendId, cityId),
            location = get(),
        )
    }
    viewModel { (stopId: String, routeId: String?, backendId: String?, cityId: String?) ->
        StationDetailViewModel(
            transit = get(),
            favorites = get(),
            stopId = StopId(stopId),
            routeId = routeId?.takeIf(String::isNotBlank)?.let(::RouteId),
            site = SiteId.of(backendId, cityId),
        )
    }
    // 工单 19:地图三屏(参数经 parametersOf 注入,风格同 RouteDetail/StationDetail)
    viewModel { (routeId: String, directionId: String, backendId: String?, cityId: String?) ->
        RouteMapViewModel(
            transit = get(),
            routeId = RouteId(routeId),
            directionId = directionId.takeIf(String::isNotBlank)?.let(::DirectionId),
            site = SiteId.of(backendId, cityId),
        )
    }
    viewModel { (stopId: String, routeId: String?, backendId: String?, cityId: String?) ->
        StationMapViewModel(
            transit = get(),
            stopId = StopId(stopId),
            routeId = routeId?.takeIf(String::isNotBlank)?.let(::RouteId),
            site = SiteId.of(backendId, cityId),
        )
    }
    viewModel { NearbyMapViewModel(transit = get(), location = get()) }
    // 工单 14:定时通勤推送列表页与编辑页(taskId 经 parametersOf 注入,空 = 新建)
    viewModel { CommuteTasksViewModel(get()) }
    viewModel { (taskId: Long?) -> CommuteTaskEditViewModel(get(), get(), taskId) }
    // 工单 13:下车提醒页(alertId 非空 = 已有提醒;routeId 等非空 = 线路详情创建上下文)
    viewModel { (args: AlightAlertArgs) ->
        AlightAlertViewModel(alerts = get(), transit = get(), args = args)
    }
    // 工单 04:仅 Wi-Fi 下载地图独立开关存储(只存值,不占用 core:datastore 既有字段语义)
    single { WifiOnlyDownloadStore(androidContext()) }
    // 列表/详情共享的公告内存缓存(详情按 noticeId 优先命中,免重新翻页;工单 10)
    single { NoticeCache() }
    viewModel {
        NoticesViewModel(
            transit = get(),
            readRepository = get(),
            cache = get(),
        )
    }
    viewModel { (noticeId: String) ->
        NoticeDetailViewModel(
            transit = get(),
            readRepository = get(),
            noticeId = noticeId,
            cache = get(),
        )
    }
    // 工单 05:「我的」页收藏统计(关注线路/关注站点)
    viewModel { ProfileViewModel(get()) }
    viewModel {
        SettingsViewModel(
            client = get(),
            alertRules = get(),
            gateway = get(),
            settingsStore = get(),
            alightAlerts = get(),
            commuteTasks = get(),
            wifiOnlyDownloadFlow = get<WifiOnlyDownloadStore>().enabledFlow(),
            setWifiOnlyDownload = { enabled -> get<WifiOnlyDownloadStore>().setEnabled(enabled) },
        )
    }
}
