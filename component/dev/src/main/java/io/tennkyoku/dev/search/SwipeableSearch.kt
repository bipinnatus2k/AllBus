package io.tennkyoku.dev.search
//
//import androidx.compose.animation.AnimatedVisibility
//import androidx.compose.foundation.layout.fillMaxWidth
//import androidx.compose.foundation.layout.padding
//import androidx.compose.foundation.lazy.LazyColumn
//import androidx.compose.foundation.lazy.LazyListScope
//import androidx.compose.material.BottomSheetScaffold
//import androidx.compose.material.ExperimentalMaterialApi
//import androidx.compose.material.FabPosition
//import androidx.compose.material.FloatingActionButton
//import androidx.compose.material.icons.Icons
//import androidx.compose.material.icons.filled.Favorite
//import androidx.compose.material.rememberBottomSheetScaffoldState
//import androidx.compose.material3.ExperimentalMaterial3Api
//import androidx.compose.material3.Icon
//import androidx.compose.material3.OutlinedTextField
//import androidx.compose.material3.Text
//import androidx.compose.runtime.Composable
//import androidx.compose.runtime.getValue
//import androidx.compose.runtime.mutableStateOf
//import androidx.compose.runtime.remember
//import androidx.compose.runtime.rememberCoroutineScope
//import androidx.compose.runtime.setValue
//import androidx.compose.ui.Alignment
//import androidx.compose.ui.Modifier
//import androidx.compose.ui.unit.dp
//import androidx.lifecycle.viewmodel.compose.viewModel
//import androidx.navigation.NavController
//import io.allbus.logic.model.RouteList
//import io.allbus.ui.MainDestinations
//import io.allbus.ui.screen.home.infospace.InfoSpace
//import io.allbus.ui.screen.home.infospace.RouteTab
//import kotlinx.coroutines.launch
//
//
//@OptIn(ExperimentalMaterialApi::class, ExperimentalMaterial3Api::class)
//@Composable
//fun SwipeableSearchScreen(
//    viewmodel: io.allbus.ui.screen.search.SwipeableSearchViewModel = viewModel(),
//    navController: NavController,
//){
//
//    val scope = rememberCoroutineScope()
//    val scaffoldState = rememberBottomSheetScaffoldState()
//
//    var query by remember { mutableStateOf("") }
//
////     var isVisible by remember { mutableStateOf ( viewmodel.resultStatus.value ) }
//    BottomSheetScaffold(
//        sheetContent = {
//            LazyColumn {
//                val routes = viewmodel.searchRoutes(query)
//                items(routes){ route: RouteList ->
//                    io.allbus.ui.screen.search.SearchResultItem(
//                        type = io.allbus.ui.screen.search.BusSearchResultItemType.RouteResult,
//                        label = route.RouteName,
//                        subLabel = route.RouteNameExt,
//                        onClick = {
//                            navController.navigate("${MainDestinations.DETAIL_PAGE_ROUTE}/${route.RouteID}") {
//                                launchSingleTop = true
//                            }
//                        }
//                    )
//                }
//            }
//            OutlinedTextField(
//                value = query,
//                onValueChange = { query = it
//                },
//                label = { Text("Search") }
//            )
//
//        },
//        scaffoldState = scaffoldState,
//        floatingActionButton = {
//            val clickCount by remember { mutableStateOf(false) }
//            FloatingActionButton(
//                onClick = {
//                    // show snackbar as a suspend function
//                    scope.launch {
//                        scaffoldState.snackbarHostState.showSnackbar("Snackbar #${!clickCount}")
//                    }
//                }
//            ) {
//                Icon(Icons.Default.Favorite, contentDescription = "Localized description")
//            }
//        },
//        floatingActionButtonPosition = FabPosition.End,
//        sheetPeekHeight = 128.dp,
//    ) { innerPadding ->
//        InfoSpace()
//        RouteTab()
//    }
//
//}
//
//@Composable
//fun AutoSuggestionList(
//    isVisible:Boolean,
//    content:  LazyListScope.() -> Unit,
//) {
//    val visible by remember { mutableStateOf(isVisible) }
//    AnimatedVisibility(
//        visible = visible,
//    ) {
//        LazyColumn(
//            modifier = Modifier
//                .fillMaxWidth()
//                .padding(64.dp),
//            horizontalAlignment = Alignment.CenterHorizontally,
//            content = content,
//        )
////        {
////           content
//
////            Text("Sheet content")
////            Spacer(Modifier.height(20.dp))
////        Button(
////            onClick = {
////                scope.launch { scaffoldState.bottomSheetState.collapse() }
////            }
////        ) {
////            Text("Click to collapse sheet")
////        }
////        }
//    }
//
//}
//
//
