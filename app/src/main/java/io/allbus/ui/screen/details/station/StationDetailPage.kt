package io.allbus.ui.screen.details.station

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import io.lunascope.bus.network.bean.RealtimeInfoListKt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationDetailPage(modifier: Modifier = Modifier,navController: NavHostController,routeId:Int, stationID: Int, upPress: () -> Unit) {

    val vm:StationDetailsViewModel = viewModel()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(text = "站点详情") },
                navigationIcon = {
                    IconButton(onClick = upPress /* 返回上一页 */) {
                        Icon(Icons.Default.ArrowBack, contentDescription = null)
                    }
                }
            )
        }
    ) { innerPadding ->

        val needRefresh = remember { mutableStateOf(false) }
        // 定时器 Flow
        val timerFlow = flow {
            while (true) {
                emit(Unit)
                delay(10000) // 延迟 10 秒
            }
        }
        // 从网络或本地获取数据
        val stationInfoData by vm.getStationInfoData(routeId = routeId, stationID = stationID).observeAsState()
        val routeDetailsUpdated = remember { derivedStateOf { stationInfoData } }

        // 监听 needRefresh 的变化，重新加载数据
        LaunchedEffect(needRefresh.value) {
            if (needRefresh.value) {
                vm.getStationInfoData(routeId = routeId, stationID = stationID)
                needRefresh.value = false
            }
        }

        // 定时刷新界面
        LaunchedEffect(Unit) {
            timerFlow.collect {
                needRefresh.value = true
            }
        }
        Column(
            modifier = modifier.padding(innerPadding)
        ) {

            LazyColumn(
                modifier = modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                stationInfoData?.forEach { busStation ->
                    item{
                        Text(
                            text = busStation.RouteName,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        Divider(Modifier.padding(horizontal = 16.dp))

                    }
                    items(busStation.RealtimeInfoList) { realtimeInfo ->
                        BusArrivalItem(realtimeInfo)
                    }
                }

            }
        }
    }
}

@Composable
fun BusArrivalItem(realtimeInfo: RealtimeInfoListKt) {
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
        Column(
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .weight(1f)
        ) {
            Text(
                text = "公交车${realtimeInfo.BusName}",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "预计到达时间：${realtimeInfo.ArriveTime}")
        }
        Text(
            text = "${realtimeInfo.SpaceNum}站",
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            modifier = Modifier.padding(end = 8.dp)
        )
    }
}
