package io.allbus.ui.screen.details.station

import android.widget.Toast
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.AllBusApplication
import io.allbus.officalapi.ktor.api.client
import io.lunascope.bus.network.bean.RouteDetailsOfStationKt
import kotlinx.coroutines.launch

class StationDetailsViewModel:ViewModel() {

    private val stationInfoLiveData = MutableLiveData<List<RouteDetailsOfStationKt>>()

    fun getStationInfoData(routeId: Int, stationID: Int): MutableLiveData<List<RouteDetailsOfStationKt>> {

        viewModelScope.launch {
            client.getStationInfoList(routeId = routeId, stationId = stationID).fold(
                onSuccess = {
                        stationInfoLiveData.value = it
                    if (it.isEmpty()) {
                        Toast.makeText(
                            AllBusApplication.appContext,
                            "stationInfoLiveData is empty!",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                onFailure = { e ->
                    Toast.makeText(AllBusApplication.appContext, e.localizedMessage, Toast.LENGTH_LONG).show()
                }
            )


        }
        return stationInfoLiveData

    }


}