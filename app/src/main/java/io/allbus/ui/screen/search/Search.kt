package io.allbus.ui.screen.search

//import kiwi.orbit.compose.ui.controls.TextField
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import io.allbus.ui.component.SmoothRoundedCornerShape
import io.allbus.ui.component.SplitLayoutScaffold
import io.allbus.ui.navigation.MainDestinations
import io.allbus.util.isKeyboardOpen
import io.tennkyoku.component.textfield.SearchTextField

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Search(
    modifier: Modifier = Modifier,
    navController: NavController,
    isExpanded: Boolean = true,
    onBack: () -> Unit,
    viewmodel: SearchViewModel = viewModel(),
) {
    Scaffold {
        Box(
            modifier = modifier
                .padding(paddingValues = it)
                .fillMaxSize()
        ) {

            val viewState by viewmodel.searchUiState.collectAsState()
            val context = LocalContext.current
            val lifecycleOwner = LocalLifecycleOwner.current
            val coroutineScope = rememberCoroutineScope()

            if (viewState.isLoading) {
                ShowLoading(modifier = modifier)
            } else if (viewState.isError) {
                Text(text = viewState.errorMessage.toString())
            } else {
                ShowSearch(
                    modifier = modifier,
                    navController = navController,
                    isExpanded = isExpanded,
                    onBack = onBack,
                    viewState = viewState,
                    searchViewModel = viewmodel
                )
            }
        }

    }



}

@OptIn(
    ExperimentalLayoutApi::class,
    ExperimentalMaterial3Api::class
)
@Composable
fun ShowSearch(
    navController: NavController,
    isExpanded: Boolean = true,
    onBack: () -> Unit,
    viewState: SearchUiState,
    searchViewModel: SearchViewModel,
    modifier: Modifier
) {
    var query by remember { mutableStateOf("") }
//    val keyboardController = LocalSoftwareKeyboardController.current
//
//    val focusRequester = remember { FocusRequester() }


    SplitLayoutScaffold(
        modifier = modifier,
        topContent = {
            Row(
                modifier = modifier
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 显示返回按钮，并添加动画效果
                IconButton(
                    onClick = onBack,
                    modifier = modifier
                        .graphicsLayer {
//                    alpha = if (isExpanded) 1f else 0f
                            rotationX = if (isExpanded) 0f else 90f
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            clip = true
                        }
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Collapse")
                }
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    modifier = Modifier.offset(y = 1.dp)
                )
                SearchTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        searchViewModel.searchRoutes(it)
                    },
                    modifier = modifier
                        .weight(1f),
//                        .focusRequester(focusRequester)
                    placeholderText = "搜索内容",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
//                    keyboardActions = KeyboardActions(onSearch = {
//                        keyboardController?.hide()
//                    })
                )
                Icon(
                    imageVector = Icons.Outlined.Clear,
                    contentDescription = null,
                    modifier = modifier
                        .clip(CircleShape)
                        .clickable { query = "" }
                        .padding(12.dp)
                        .size(24.dp)
                )
            }
        }) {
        Column(
            modifier = modifier.padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = modifier.fillMaxWidth()
            ) {
                //TODO rewrite by flow  to support immediate refreshing
//                val historySearchList  by remember { mutableStateOf(searchViewModel.getSearchHistory() ) }
//                FlowRow {
//                    historySearchList.map { history ->
//                        val showDeleteIcon by remember { mutableStateOf(true) }
//                        AssistChip(
//                            modifier = modifier
//                            ,
//                            onClick = {
//                                Log.d("historyRouteId", "${history.routeId}")
//                                navController.navigate("${MainDestinations.ROUTE_DETAIL_PAGE_ROUTE}/${history.routeId}") {
//                                    launchSingleTop = true
//                                }
//                            },
//                            label = { Text(text = history.name) },
//                            shape = CircleShape,
//                            trailingIcon = {
//                                if (showDeleteIcon) {
//                                    Icon(
//                                        imageVector = Icons.Default.Close,
//                                        contentDescription = null,
//                                        modifier = Modifier.clickable {
//                                            searchViewModel.delSearchHistory(id = history.id)
//                                        }
//                                    )
//                                }
//
//                            }
//                        )
//                    }
//
//                }
            }

            AnimatedVisibility(
                visible = viewState.queryString.isNotEmpty() && isKeyboardOpen(),
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .clip(SmoothRoundedCornerShape(32.dp))
            ) {
                LazyColumn(
                    modifier = modifier.animateContentSize(spring(stiffness = Spring.StiffnessLow)),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(viewState.result) { _, route ->
                        SearchResultItem(
                            type = BusSearchResultItemType.RouteResult,
                            label = route.RouteName,
                            subLabel = route.RouteNameExt,
                            onClick = {
                                Log.d("routeId", "${route.RouteID}")
                                searchViewModel.putSearchHistory(
                                    routeId = route.RouteID,
                                    routeName = route.RouteName,
                                    location = null
                                )
                                navController.navigate("${MainDestinations.ROUTE_DETAIL_PAGE_ROUTE}/${route.RouteID}") {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }
                }
//                LazyColumn(
//                    modifier = Modifier.animateContentSize(spring(stiffness = Spring.StiffnessLow)),
//                    verticalArrangement = Arrangement.spacedBy(2.dp)
//                ) {
//                    items(
//                        searchSuggestions,
//                        key = { it }
//                    ) { suggestion ->
//                        SearchSuggestionItem(
//                            suggestion = suggestion,
//                            onClick = {
//                                query = query.copy(
//                                    text = suggestion,
//                                    selection = TextRange(suggestion.length)
//                                )
//                                keyboardController?.hide()
//                            },
//                            onCompleted = {
//                                query = query.copy(
//                                    text = suggestion,
//                                    selection = TextRange(suggestion.length)
//                                )
//                            },
//                            modifier = Modifier.animateItemPlacement()
//                        )
//                    }
//                }
            }

//            Tabs(
//                items = listOf("歌曲", "歌单", "艺人"),
//                label = { _, label -> label },
//                selectedIndex = searchType,
//                onClick = { index, _ -> searchType = index },
//                modifier = Modifier.padding(vertical = 8.dp)
//            )
        }
//        if (searchResult?.data?.isNotEmpty() == true) {
//            Items(
//                items = searchResult.data,
//                key = { _, item ->
//                    when (item) {
//                        is Song -> item.id
//                        is Playlist -> item.id
//                        is Artist -> item.id
//                        else -> error("Invalid search type")
//                    }
//                },
//                canLoadMore = true,
//                onLoadMore = {
//                    scope.launch(Dispatchers.IO) {
//                        context.withException {
//                            searchResult.load()
//                        }
//                    }
//                }
//            ) { _, item, shapeModifier ->
//                when (item) {
//                    is Song -> SongItem(
//                        song = item,
//                        onClick = {
//                            scope.launch {
//                                addToMainPlaylistAndPlay(item)
//                            }
//                        },
//                        modifier = shapeModifier
//                    )
//                    is Playlist -> TracklistItem(
//                        playlist = item,
//                        onClick = {
//                            tracklist = item
//                            navController.navigate("tracklist")
//                        },
//                        modifier = shapeModifier
//                    )
//                    is Artist -> ArtistItem(
//                        artist = item,
//                        onClick = {},
//                        modifier = shapeModifier
//                    )
//                }
//            }
//        } else {
//            Box(
//                modifier = Modifier
//                    .fillMaxSize()
//                    .navigationBarsPadding(),
//                contentAlignment = Alignment.Center
//            ) {
//                if (query.text.isNotBlank()) {
//                    LoadingIndicator()
//                } else {
//                    Text(
//                        text = "输入搜索内容",
//                        modifier = Modifier
//                            .padding(16.dp)
//                            .clip(SmoothRoundedCornerShape(24.dp))
//                            .background(99.n1 withNight 25.n1)
//                            .padding(24.dp, 16.dp),
//                        style = MaterialTheme.typography.titleMedium
//                    )
//                }
//            }
//        }
    }
}

@Composable
fun ShowLoading(modifier: Modifier) {
    Box(modifier = modifier
        .fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(text = "Loading ...")
    }
}
