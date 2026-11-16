package io.allbus.ui.screen.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import io.allbus.ui.component.ExpandableAppTopBar
import io.allbus.ui.navigation.MainDestinations
import io.allbus.ui.screen.home.infospace.InfoSpace
import io.allbus.ui.screen.home.routetab.RouteTab
import io.tennkyoku.compose.material.ContentAlpha
import io.tennkyoku.compose.material.LocalContentAlpha

@Composable
fun HomePage(
    modifier: Modifier = Modifier,
    navController: NavController,
) {
    Scaffold(
        modifier = modifier.padding(),
        topBar = {

            ExpandableAppTopBar(
                titleContent = {
                    Column {
                        InfoSpace(
                            modifier = modifier.padding(all = 10.dp)
                        )
                    }


                },
                expandedContent = {
                    ExpandedHeaderContent()
                },
            )
        },
        bottomBar = {
            BottomAppBar {
                // Leading icons should typically have a high content alpha
                CompositionLocalProvider(LocalContentAlpha provides ContentAlpha.high) {
                    IconButton(onClick = { /* doSomething() */ }) {
                        Icon(Icons.Filled.Menu, contentDescription = "Localized description")
                    }
                }
                // The actions should be at the end of the BottomAppBar. They use the default medium
                // content alpha provided by BottomAppBar
                Spacer(Modifier.weight(1f, true))
                IconButton(onClick = {
                    navController.navigate(MainDestinations.NOTICE_PAGE_ROUTE) {
                        launchSingleTop = true
                    }
                }) {
                    Icon(Icons.Filled.Notifications, contentDescription = "Localized description")
                }
                IconButton(onClick = {
                    navController.navigate(MainDestinations.SETTING_PAGE_ROUTE) {
                        launchSingleTop = true
                    }
                }) {
                    Icon(Icons.Filled.Settings, contentDescription = "Localized description")
                }
                IconButton(onClick = {
                    navController.navigate(MainDestinations.ABOUT_PAGE_ROUTE) {
                        launchSingleTop = true
                    }
                }) {
                    Icon(Icons.Filled.Info, contentDescription = "Localized description")
                }

            }

        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    navController.navigate(MainDestinations.SEARCH_PAGE_ROUTE) {
                        launchSingleTop = true
                    }
                },
                text = {
                    Text(text = "Search")
                },
                icon = {
                    Icon(Icons.Default.Search, contentDescription = "Expand")
                })
        },
        content = {
            Column(
                modifier = modifier.padding(it)
            ) {
                RouteTab(
                    modifier = modifier.fillMaxSize()
                )
            }
//            ExpandableIconButtonWithAnimation(
//                navController = navController
//            )
        }
    )
}

