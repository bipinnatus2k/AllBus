package io.allbus.ui.screen.home.routetab


//import io.lunascope.bus.repository.RecentBrowseItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LeadingIconTab
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RouteTab(modifier: Modifier = Modifier) {

    val tabs = RouteTabsItems.values()
    val selectedIndex by remember { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(
        initialPage = selectedIndex,//初始页码
        initialPageOffsetFraction = 0f,
        pageCount = { tabs.size }
    )
    val coroutineScope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .background(
                color =  MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.2f),
                shape = RoundedCornerShape(45.dp)
            )
    ) {
        TabRow(
            modifier = Modifier.clip(CircleShape),
            selectedTabIndex = pagerState.currentPage,//展示的页码，和Pager的保持一致
            divider = {},
            /* Disable the built-in divider */
//            edgePadding = Keyline1,
            indicator = { tabPositions ->
                TabRowDefaults.Indicator(
                    modifier = Modifier
                        .tabIndicatorOffset(tabPositions[pagerState.currentPage])
                        .fillMaxSize()
                        .padding(1.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                )
            },
        ) {
            tabs.forEachIndexed { index, data ->

                val hasSelected = pagerState.currentPage == index

//                ChoiceChipContent(
//                    modifier = Modifier
//                        .border(
//                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
//                            shape = CircleShape
//                        )
//                        .drawBehind { }
//                        .clip(CircleShape)
//                        .clickable {
//                            coroutineScope.launch {
//                                pagerState.scrollToPage(index, 0f)//Tab被点击后让Pager中内容动画形式滑动到目标页
//                            }
//                        },
//                    selected = pagerState.currentPage == index,
//                    label = {
//                        Text(text = data.title)
//                    },
//                    labelTextStyle = TextStyle.Default,
//                    labelColor = Color.Black,
//                    leadingIcon = {
//                        Icon(data.icon, contentDescription = "")
//                    },
//                    leadingIconColor = Color.Black,
//                    minHeight = 20.dp,
//                    paddingValues = PaddingValues(2.dp)
//                )
                LeadingIconTab(
                    modifier = Modifier
                        .zIndex(2f),
                    selected = hasSelected,
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        coroutineScope.launch {
                            pagerState.scrollToPage(index, 0f)//Tab被点击后让Pager中内容动画形式滑动到目标页
                        }
                    },
                    text = {
                        Text(text = data.title)
                    },
                    icon = { Icon(data.icon, contentDescription = "") },
                    interactionSource = NoRippleInteractionSource()
                )
            }
        }
        HorizontalPager(
            modifier = Modifier,
            state = pagerState,
            pageSpacing = 0.dp,
            userScrollEnabled = true,
            reverseLayout = false,
            contentPadding = PaddingValues(0.dp),
            beyondViewportPageCount = 0,
            pageSize = PageSize.Fill,
            flingBehavior = PagerDefaults.flingBehavior(state = pagerState),
            key = null,
            // 新版 foundation 移除了 pageNestedScrollConnection 参数,嵌套滚动由 Pager 内部处理
            pageContent =  { page ->
                Box(
                    modifier = modifier
                        .fillMaxWidth()
                ) {
                    RouteListTabs(index = page)
                }
            }
        )
    }

}

@Composable
fun RouteListTabs(index: Int) {
    val tabViewModel: TabViewModel = viewModel()
    when (index) {
        RouteTabsItems.Favorite.ordinal -> {
            FavoriteRouteTab(viewModel = tabViewModel)
        }
        RouteTabsItems.History.ordinal -> {

//            val recentBrowseList = tabViewModel.getRecentBrowseList()
//            RecentBrowseTab(recentBrowseList)
        }
        RouteTabsItems.Nearby.ordinal -> {
            NearbyRouteTab(viewModel = tabViewModel)
        }
    }

}

@Composable
fun NearbyRouteTab(viewModel: TabViewModel) {

    LazyColumn {
//        itemsIndexed(items = ){
//
//        }

    }
}

//@Composable
//fun RecentBrowseTab(recentBrowseList: List<RecentBrowseItem>) {
//
//    LazyColumn(modifier = Modifier){
//        items(recentBrowseList){
//            when (it.itemType) {
//                "route" -> {
//                    BusRouteHistoryItem(name = it.itemName, location = it.itemLocation)
//                }
//                "station" -> {
//                    BusStationHistoryItem(name = it.itemName, location = it.itemLocation)
//                }
//                "location" -> {
//                    LocationHistoryItem(name = it.itemName, location = it.itemLocation)
//                }
//            }
//        }
//    }
//}

@Composable
fun FavoriteRouteTab(viewModel: TabViewModel) {

}


class NoRippleInteractionSource : MutableInteractionSource {
    override val interactions: Flow<Interaction> = emptyFlow()
    override suspend fun emit(interaction: Interaction) {}
    override fun tryEmit(interaction: Interaction) = true
}



