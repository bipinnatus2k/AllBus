package io.allbus.ui.screen.details.route

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import io.allbus.ui.navigation.MainDestinations
import io.allbus.ui.screen.search.ShowLoading
import io.lunascope.bus.network.bean.RStaRealTInfoList
import io.lunascope.bus.network.bean.SegmentList
import io.lunascope.bus.network.bean.StationNode
import io.starsc0pe.common.ui.component.AppScaffold
import io.tennkyoku.utils.reformatDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


@Composable
fun RouteDetailPage(
    modifier: Modifier = Modifier,
    navController: NavHostController,
    routeId: Int,
    onBack: () -> Unit,
) {
    AppScaffold(
        title = "线路详情",
        onBack = onBack
    ) {
        val vm: RouteDetailsViewModel = viewModel()


        val lifecycleOwner = LocalLifecycleOwner.current

        val routeDetailsUiState by vm.routeDetailsUiState.collectAsStateWithLifecycle()


        LaunchedEffect(key1 = Unit, block = {

            lifecycleOwner.lifecycleScope.launch {
                vm.mIntent.send(RouteDetailsIntent.FetchRouteInfo(routeId = routeId))
            }
        })



        when (routeDetailsUiState) {
            RouteDetailsUiState.Loading -> ShowLoading(modifier = modifier)
            is RouteDetailsUiState.Error -> ErrorInfoContainer((routeDetailsUiState as RouteDetailsUiState.Error).exception)
            is RouteDetailsUiState.Success -> {
                val routeStatusUiState by vm.routeStatusUiState.collectAsStateWithLifecycle()
                (routeDetailsUiState as RouteDetailsUiState.Success).routeInfo.let { routeStatData ->
                    var index by remember { mutableIntStateOf(0) }
                    RouteStatusContent(
                        modifier = modifier.padding(paddingValues = it),
                        segment = routeStatData.SegmentList?.get(index)!!,
                        routeId = routeStatData.RouteID!!,
                        lifecycleOwner = lifecycleOwner,
                        navController = navController,
                        routeStatusUiState = routeStatusUiState,
                        onRefresh = suspend {
                            vm.mIntent.send(
                                RouteDetailsIntent.FetchRouteRealtimeStatus(
                                    routeId = routeId,
                                    segmentId = routeStatData.SegmentList?.get(index)!!.SegmentID
                                )
                            )
                        },
                        onSwitch = {
                            index = when (index) {
                                0 -> 1
                                else -> 0
                            }
                        }
                    )
                }


            }
        }


    }


}

@Composable
private fun RouteStatusContent(
    modifier: Modifier,
    lifecycleOwner: LifecycleOwner,
    routeStatusUiState: RouteStatusUiState,
    navController: NavHostController,
//    routeStatData: RouteStatData,
    onRefresh: suspend () -> Unit,
    onSwitch: () -> Unit,
    segment: SegmentList,
    routeId: Int
) {


    LaunchedEffect(key1 = Unit, block = {
        lifecycleOwner.lifecycleScope.launch {
            while (true) {
                // 这里添加刷新数据的逻辑，可以是网络请求、数据库查询等
                onRefresh()

                // 延迟一定时间后再次执行刷新操作（这里延迟5秒，可以根据需求调整）
                delay(5000)
            }
        }
    })

    when (routeStatusUiState) {
        is RouteStatusUiState.Error -> {
            ErrorInfoContainer(routeStatusUiState.exception)
        }

        RouteStatusUiState.Loading -> {
            ShowLoading(modifier = modifier)
        }

        is RouteStatusUiState.Success -> {
            LazyColumn(
                modifier = modifier
            ) {
                item {
                    RouteInfoContent(
                        startStation = segment.StationList.first().StationName,
                        lastStation = segment.StationList.last().StationName,
                        startTime = segment.FirstTime.reformatDate("yyyy-MM-dd hh:mm:ss", "hh:mm")
                            .toString(),
                        endingTime = segment.LastTime.reformatDate("yyyy-MM-dd hh:mm:ss", "hh:mm")
                            .toString(),
                        routePrice = segment.RoutePrice.toString(),
                        onSwitchClick = onSwitch
                    )

                    Text(
                        text = "站点列表：",
                        fontSize = 16.sp,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                items(items = segment.StationList) { station ->
                    Column {
                        StationDetail(
                            station = station,
                            navController = navController,
                            routeId = routeId
                        )
                        routeStatusUiState.routeStatus.RStaRealTInfoList.forEach {
                            if (it.StationID == station.StationID) {
                                if (it.ExpArriveBusStaNum != 0) {
                                    BusArrivedItem(it)
                                }
                                if (it.StopBusStaNum != 0) {
                                    BusStoppedItem(it)
                                }
                            }
                        }
                    }

                }

            }
        }
    }


}

@Composable
private fun BusStoppedItem(it: RStaRealTInfoList) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Color.Red)
        )
        Text(text = "有${it.StopBusStaNum}辆到站")
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "第${it.RStanum+1}站",
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            modifier = Modifier.padding(end = 8.dp)
        )
    }

}

@Composable
private fun BusArrivedItem(it: RStaRealTInfoList) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Color.Green)
        )
        Text(text = "有${it.ExpArriveBusStaNum}辆离站")
        Text(
            text = "第${it.RStanum}站",
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            modifier = Modifier.padding(end = 8.dp)
        )
    }

}

@Composable
fun ErrorInfoContainer(exception: Exception) {
    Box {
        exception.localizedMessage?.let { it1 ->
            Text(
                text = it1
            )
        }
    }
}


// 声明站点详情页面组件
@Composable
fun StationDetail(
    station: StationNode,
    navController: NavController,
    routeId: Int
) {
    Row(
        modifier = Modifier.padding(bottom = 8.dp)
    ) {

        Text(
            text = "StationID: ${station.StationID}. ",
            fontSize = 16.sp,
            modifier = Modifier
                .width(48.dp)
                .clickable {
                    Log.d("StationID", station.StationID)
                    navController.navigate("${MainDestinations.STATION_DETAIL_PAGE_ROUTE}/${station.StationID}&${routeId}") {
                        launchSingleTop = true
                    }
                }
        )

        Column {
            Text(
                text = station.StationName,
                fontSize = 16.sp,
                modifier = Modifier.padding(bottom = 4.dp)
            )

            Text(
                text = "经度：${station.StationPostion.Longitude}, 纬度：${station.StationPostion.Latitude}",
                fontSize = 14.sp,
                modifier = Modifier.padding(bottom = 4.dp)
            )

            Text(
                text = "速度:${station.Speed}|DualSerial:${station.DualSerial}|StationSort:${station.StationSort}|Memo:${station.Stationmemo}|SectionList:${station.StationSectionList}",
                fontSize = 14.sp,
                modifier = Modifier.padding(bottom = 4.dp)
            )

        }
    }
}


//@Composable
//fun DecoupledConstraintLayout(
//    routeStatusDataModel: RouteStatData,
//    realtimeStatusModel: RouteStatusRealtimeInfoListBean
//) {
//    val stationModel = remember { routeStatusDataModel.SegmentList!![0].StationList }
//    BoxWithConstraints {
//        val constraints = if (minWidth < 600.dp) {
//            decoupledConstraints(margin = 16.dp) // Portrait constraints
//        } else {
//            decoupledConstraints(margin = 32.dp) // Landscape constraints
//        }
//
//        ConstraintLayout(constraints) {
//            RouteInfoContent(
//                modifier = Modifier.layoutId("routeInfoContent"),
//                startStation = "起始",
//                lastStation = "重点",
//                startTime = "",
//                endingTime = "",
//                routePrice = "票价",
//                onSwitchClick = {
//
//                }
//            )
////            RouteRealtimeStatusContent(
////                modifier = Modifier.layoutId("routeStatusContent"),
////                stationModel = stationModel,
//////                realtimeStatusModel = realtimeStatusModel
////            )
//        }
//    }
//}
//
//private fun decoupledConstraints(margin: Dp): ConstraintSet {
//    return ConstraintSet {
//        val routeStatData = createRefFor("routeStatusContent")
//        val routeInfoContent = createRefFor("routeInfoContent")
//
//
//        constrain(routeInfoContent) {
//            top.linkTo(parent.top, margin = margin)
//        }
//
//        constrain(routeStatData) {
//            top.linkTo(routeInfoContent.bottom, margin = margin)
//        }
//    }
//}


