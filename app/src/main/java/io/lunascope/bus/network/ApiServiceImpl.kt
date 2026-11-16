package io.lunascope.bus.network

import io.allbus.officalapi.ktor.api.ApiService
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.lunascope.bus.Constant
import io.lunascope.bus.network.bean.AllRouteData
import io.lunascope.bus.network.bean.NewInfo
import io.lunascope.bus.network.bean.RouteDetailsOfStationKt
import io.lunascope.bus.network.bean.RouteStatData
import io.lunascope.bus.network.bean.RouteStatusRealtimeInfoListBean
import io.lunascope.bus.network.bean.StationSearchResult

class ApiServiceImpl(private val httpClient: HttpClient) : ApiService {

    private val apiUrl = "${Constant.baseURL}/BusService"

    override suspend fun getAllRouteData(): Result<AllRouteData> {
        return runCatching {
            httpClient.get("$apiUrl/Require_AllRouteData/") {
                ApiTaken.getTakenMap().forEach {
                    parameter(it.key, it.value)
                }

            }.body()
        }

    }

    override suspend fun getNewInfo(index: Int): Result<List<NewInfo>> = runCatching{
        httpClient.get("$apiUrl/Query_ByNewInfoPartNP/") {
                ApiTaken.getTakenMap().forEach {
                    parameter(it.key, it.value)
                }
                parameter("Index", index)
            }.body()
    }

    override suspend fun getRouteStatData(routeId: Int): Result<List<RouteStatData>> = runCatching {
        httpClient.get("$apiUrl/Require_RouteStatData/") {
            ApiTaken.getTakenMap().forEach {
                parameter(it.key, it.value)
            }
            parameter("RouteID", routeId.toString())
        }.body()
    }

    override suspend fun queryStationByName(stationName: String): Result<List<StationSearchResult>> =
        runCatching {
            httpClient.get("$apiUrl/Query_StaByStationNameOri/") {
                ApiTaken.getTakenMap().forEach {
                    parameter(it.key, it.value)
                }
                parameter("StationName", stationName)
            }.body()
        }

    override suspend fun getRouteStatusRealTimeInfoList(
        routeId: Int,
        segmentId: Int
    ): Result<RouteStatusRealtimeInfoListBean> = runCatching {
        httpClient.get("$apiUrl/Query_ByRouteID/") {
            ApiTaken.getTakenMap().forEach {
                parameter(it.key, it.value)
            }
            parameter("RouteID", routeId)
            parameter("SegmentID", segmentId)
        }.body()
    }

    override suspend fun getStationInfoList(
        routeId: Int?,
        stationId: Int
    ): Result<List<RouteDetailsOfStationKt>> = runCatching {

        httpClient.get("$apiUrl/Query_ByStationID/") {
            ApiTaken.getTakenMap().forEach {
                parameter(it.key, it.value)
            }
            if (routeId != null) {
                parameter("RouteID", -1)
            } else {
                parameter("RouteID", -1)
            }
            parameter("StationID", stationId)
        }.body()

    }
}