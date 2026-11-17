package io.allbus.di

import io.allbus.feature.home.HomeViewModel
import io.allbus.feature.notices.NoticesViewModel
import io.allbus.feature.routedetail.RouteDetailViewModel
import io.allbus.feature.search.SearchViewModel
import io.allbus.feature.settings.SettingsViewModel
import io.allbus.feature.stationdetail.StationDetailViewModel
import io.allbus.core.datastore.SettingsStore
import org.koin.core.module.dsl.*
import org.koin.dsl.module

/** feature ViewModels(koinViewModel 在 NavBackStackEntry 作用域注入 SavedStateHandle)。 */
val featureModules = module {
    viewModel { HomeViewModel(get(), get()) }
    viewModel { SearchViewModel(get(), get()) }
    viewModel { RouteDetailViewModel(get(), get(), get(), get()) }
    viewModel { StationDetailViewModel(get(), get(), get()) }
    viewModel { NoticesViewModel(get()) }
    viewModel {
        SettingsViewModel(
            client = get(),
            alertRuleDao = get(),
            onActivate = { backendId -> get<SettingsStore>().setActiveBackendId(backendId) },
        )
    }
}
