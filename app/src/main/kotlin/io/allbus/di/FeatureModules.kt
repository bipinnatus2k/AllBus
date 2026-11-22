package io.allbus.di

import io.allbus.feature.home.FavoriteDetailViewModel
import io.allbus.feature.home.HistoryDetailViewModel
import io.allbus.feature.home.HomePanelPreview
import io.allbus.feature.home.HomeViewModel
import io.allbus.feature.home.NearbyStopDetailViewModel
import io.allbus.feature.notices.NoticesViewModel
import io.allbus.feature.routedetail.RouteDetailViewModel
import io.allbus.feature.search.SearchViewModel
import io.allbus.feature.settings.SettingsViewModel
import io.allbus.feature.stationdetail.StationDetailViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** feature ViewModels(koinViewModel 在 NavBackStackEntry 作用域注入 SavedStateHandle)。 */
val featureModules = module {
    // 主页预览快照(跨目的地的过渡首帧种子):主页 VM 记录,三张详情页 VM 读取
    single { HomePanelPreview() }
    viewModel { HomeViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { FavoriteDetailViewModel(get(), get(), get()) }
    viewModel { HistoryDetailViewModel(get(), get(), get()) }
    viewModel { NearbyStopDetailViewModel(get(), get(), get(), get()) }
    viewModel { SearchViewModel(get(), get()) }
    viewModel { RouteDetailViewModel(get(), get(), get(), get()) }
    viewModel { StationDetailViewModel(get(), get(), get()) }
    viewModel { NoticesViewModel(get()) }
    viewModel {
        SettingsViewModel(
            client = get(),
            alertRuleDao = get(),
            gateway = get(),
        )
    }
}
