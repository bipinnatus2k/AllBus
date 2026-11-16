package io.allbus.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.allbus.ui.screen.about.AboutPage
import io.allbus.ui.screen.details.route.RouteDetailPage
import io.allbus.ui.screen.details.station.StationDetailPage
import io.allbus.ui.screen.home.HomePage
import io.allbus.ui.screen.notification.NoticePage
import io.allbus.ui.screen.search.Search
import io.allbus.ui.screen.setting.SettingsPage

@Composable
fun AnimatedAppNavGraph(
    modifier: Modifier = Modifier,
    finishActivity: () -> Unit = {},
    navController: NavHostController = rememberNavController(),
    startDestination: String = MainDestinations.HOME_PAGE_ROUTE,
) {


    val actions = remember(navController) { MainActions(navController) }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {

        composable(
            route = MainDestinations.HOME_PAGE_ROUTE,
            enterTransition = {
                when (initialState.destination.route) {
                    MainDestinations.SEARCH_PAGE_ROUTE ->
                        slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left, animationSpec = tween(700))
                    else -> null
                }
            },
            exitTransition = {
                when (targetState.destination.route) {
                    MainDestinations.SEARCH_PAGE_ROUTE ->
                        slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Left, animationSpec = tween(700))
                    else -> null
                }
            },
            popEnterTransition = {
                when (initialState.destination.route) {
                    MainDestinations.SEARCH_PAGE_ROUTE ->
                        slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = tween(700))
                    else -> null
                }
            },
            popExitTransition = {
                when (targetState.destination.route) {
                    MainDestinations.SEARCH_PAGE_ROUTE ->
                        slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = tween(700))
                    else -> null
                }
            }

        ) {
            HomePage(navController = navController)
            // Intercept back in Onboarding: make it finish the activity
            BackHandler {
                finishActivity()
            }
        }

        composable(
            route = MainDestinations.SEARCH_PAGE_ROUTE,
            enterTransition = {
                when (initialState.destination.route) {
                    MainDestinations.HOME_PAGE_ROUTE ->
                        slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = tween(700))
                    else -> null
                }
            },
            exitTransition = {
                when (targetState.destination.route) {
                    MainDestinations.HOME_PAGE_ROUTE ->
                        slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Left, animationSpec = tween(700))
                    else -> null
                }
            },
            popEnterTransition = {
                when (initialState.destination.route) {
                    MainDestinations.HOME_PAGE_ROUTE ->
                        slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = tween(700))
                    else -> null
                }
            },
            popExitTransition = {
                when (targetState.destination.route) {
                    MainDestinations.HOME_PAGE_ROUTE ->
                        slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = tween(700))
                    else -> null
                }
            },

        ){backStackEntry: NavBackStackEntry ->
            Search(navController = navController, onBack = { actions.upPress(backStackEntry) })
        }

        composable(MainDestinations.ABOUT_PAGE_ROUTE) {backStackEntry: NavBackStackEntry ->
            AboutPage(navController = navController, onBack = { actions.upPress(backStackEntry) })
        }

        composable(MainDestinations.SETTING_PAGE_ROUTE) {backStackEntry: NavBackStackEntry ->
            SettingsPage(navController = navController, onBack = { actions.upPress(backStackEntry) })
        }

        composable(MainDestinations.NOTICE_PAGE_ROUTE) {backStackEntry: NavBackStackEntry ->
            NoticePage(navController = navController, onBack = { actions.upPress(backStackEntry) })
        }


        //notice: the {} have to wrapper the variable,or navigation will throw
        // "Navigation destination that matches request NavDeepLinkRequest cannot
        // be found in the navigation graph NavGraph" error
        composable("${MainDestinations.ROUTE_DETAIL_PAGE_ROUTE}/{${MainDestinations.ROUTE_DETAIL_ID_KEY}}",
            arguments = listOf(
                navArgument(name = MainDestinations.ROUTE_DETAIL_ID_KEY) { type = NavType.IntType }
            )
        )
        { backStackEntry: NavBackStackEntry ->

            val arguments = requireNotNull(backStackEntry.arguments)
            val currentRouteId = arguments.getInt(MainDestinations.ROUTE_DETAIL_ID_KEY)
            RouteDetailPage(
                navController = navController,
                routeId = currentRouteId,
                onBack = {
                    actions.upPress(backStackEntry)
                }
            )
        }

        composable("${MainDestinations.STATION_DETAIL_PAGE_ROUTE}/{${MainDestinations.STATION_DETAIL_ID_KEY}}&{${MainDestinations.ROUTE_DETAIL_ID_KEY}}",
            arguments = listOf(
                navArgument(name = MainDestinations.STATION_DETAIL_ID_KEY) { type = NavType.IntType },
                navArgument(name = MainDestinations.ROUTE_DETAIL_ID_KEY) { type = NavType.IntType }
            )
        )
        { backStackEntry: NavBackStackEntry ->

            val arguments = requireNotNull(backStackEntry.arguments)
            val currentStationID = arguments.getInt(MainDestinations.STATION_DETAIL_ID_KEY)
            val currentRouteID = arguments.getInt(MainDestinations.ROUTE_DETAIL_ID_KEY)
            StationDetailPage(
                navController = navController,
                routeId = currentRouteID,
                stationID = currentStationID
            ) {
                actions.upPress(backStackEntry)
            }
        }
    }
}


