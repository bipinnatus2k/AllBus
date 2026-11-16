package io.allbus.ui.screen.details.route

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.officalapi.ktor.api.client
import io.lunascope.bus.network.bean.RouteStatData
import io.lunascope.bus.network.bean.RouteStatusRealtimeInfoListBean
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.launch

class RouteDetailsViewModel : ViewModel() {

    val mIntent = Channel<RouteDetailsIntent>(Channel.UNLIMITED)

    //为了保证不能在UI中修改状态，我们应该定义一个可变的StateFlow与一个不可变的StateFlow
    private val _routeDetailsUiState = MutableStateFlow<RouteDetailsUiState>(RouteDetailsUiState.Loading)

    private val _routeStatusUIState = MutableStateFlow<RouteStatusUiState>(RouteStatusUiState.Loading)
    val routeDetailsUiState: StateFlow<RouteDetailsUiState>
    get() = _routeDetailsUiState.asStateFlow()

    val routeStatusUiState: StateFlow<RouteStatusUiState>
        get() = _routeStatusUIState.asStateFlow()


    init {
        handleIntent()
    }

    private fun handleIntent() {
        viewModelScope.launch {
            mIntent.consumeAsFlow().collect {
                when (it) {
                    is RouteDetailsIntent.FetchRouteInfo -> fetchRouteInfo(routeId = it.routeId)
                    is RouteDetailsIntent.FetchRouteRealtimeStatus -> fetchRouteStatus(routeId = it.routeId, segmentId = it.segmentId)
                    else -> {}
                }
            }
        }
    }


    private fun fetchRouteInfo(
        routeId: Int
    ){
        viewModelScope.launch {
            client.getRouteStatData(routeId = routeId).fold(
                onSuccess = {
                    if (it.isNotEmpty()) {
                        _routeDetailsUiState.value = RouteDetailsUiState.Success(routeInfo = it.first())
                    } else {
                        _routeDetailsUiState.value = RouteDetailsUiState.Error(Exception("routeStatData is empty!"))
                    }
                },
                onFailure = { e ->
                    _routeDetailsUiState.value = RouteDetailsUiState.Error(Exception(e.localizedMessage))
                }
            )


        }
    }

    private fun fetchRouteStatus(routeId: Int,segmentId: Int){
        viewModelScope.launch {
            client.getRouteStatusRealTimeInfoList(routeId = routeId, segmentId = segmentId).fold(
                onSuccess = {
                    if (it.RStaRealTInfoList.isNotEmpty()){
                        _routeStatusUIState.value = RouteStatusUiState.Success(routeStatus = it)
                    }else{
                        if (it.IsEnd.isNullOrEmpty()){
                            _routeStatusUIState.value = RouteStatusUiState.Success(routeStatus = it)
                        }else{
                            _routeStatusUIState.value = RouteStatusUiState.Error(Exception("unexpected error!"))
                        }
                    }
                },
                onFailure = { e ->
                    _routeStatusUIState.value = RouteStatusUiState.Error(Exception(e.localizedMessage))
                }
            )
        }
    }



}

sealed interface RouteDetailsUiState{
    data class Success(val routeInfo: RouteStatData) : RouteDetailsUiState
    object Loading: RouteDetailsUiState
    data class Error(val exception: Exception):RouteDetailsUiState
}

sealed interface RouteStatusUiState{
    data class Success(val routeStatus: RouteStatusRealtimeInfoListBean) : RouteStatusUiState
    object Loading: RouteStatusUiState
    data class Error(val exception: Exception):RouteStatusUiState
}

sealed class RouteDetailsIntent{

    data class FetchRouteInfo(val routeId: Int) : RouteDetailsIntent()

    data class FetchRouteRealtimeStatus(val routeId: Int, val segmentId: Int): RouteDetailsIntent()

    object switchDirection: RouteDetailsIntent()

}





