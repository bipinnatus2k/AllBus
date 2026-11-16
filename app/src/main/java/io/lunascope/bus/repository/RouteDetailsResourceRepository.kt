package io.lunascope.bus.repository

import io.lunascope.bus.network.bean.RouteStatData
import kotlinx.coroutines.flow.Flow

interface RouteDetailsResourceRepository {

    fun observeRouteDetailsInfo(

    ): Flow<RouteStatData>

}