package io.allbus.officalapi.ktor.api

import io.lunascope.bus.network.ApiServiceImpl
import io.lunascope.bus.network.bean.AllRouteData
import io.lunascope.bus.network.bean.NewInfo
import io.lunascope.bus.network.bean.RouteDetailsOfStationKt
import io.lunascope.bus.network.bean.RouteStatData
import io.lunascope.bus.network.bean.RouteStatusRealtimeInfoListBean
import io.lunascope.bus.network.bean.StationSearchResult

interface ApiService {

    companion object {
        val instance = ApiServiceImpl(httpClient)

//        val newsInstance = ApiServiceImpl(okHttpClient)
    }


    suspend fun getNewInfo(index: Int): Result<List<NewInfo>>
    suspend fun getAllRouteData(): Result<AllRouteData>
    suspend fun getRouteStatData(routeId: Int): Result<List<RouteStatData>>
    suspend fun getStationInfoList(
        routeId: Int? = null,
        stationId: Int,
    ): Result<List<RouteDetailsOfStationKt>>

    suspend fun getRouteStatusRealTimeInfoList(
        routeId: Int,
        segmentId: Int,
    ): Result<RouteStatusRealtimeInfoListBean>

    suspend fun queryStationByName(stationName: String): Result<List<StationSearchResult>>
}
