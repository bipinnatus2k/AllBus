package io.allbus.feature.stationdetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.PollKey
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StationDetailUiState(
    val arrivals: Realtime<StopArrivals> = Realtime.Loading,
    val favorite: Boolean = false,
    val nowMs: Long = 0,
)

/** 站点到站屏(推拉统一入口的第二个实时消费者)。 */
class StationDetailViewModel(
    private val transit: TransitClient,
    private val favorites: FavoriteRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val stopId = StopId(savedStateHandle.get<String>("stopId") ?: "")
    val routeId: String? = savedStateHandle.get<String>("routeId")?.takeIf { it.isNotBlank() }
    private val routeIdValue: RouteId? = routeId?.let(::RouteId)

    private val favorite = MutableStateFlow(false)

    // 每秒时钟只在有订阅者时运行(WhileSubscribed 生命周期),不随 VM 常驻
    private val now = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1_000)
        }
    }

    val state: StateFlow<StationDetailUiState> = kotlinx.coroutines.flow.combine(
        transit.observeStopArrivals(stopId, routeId = routeIdValue),
        favorite,
        now,
    ) { arrivals, fav, nowMs ->
        StationDetailUiState(arrivals = arrivals, favorite = fav, nowMs = nowMs)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StationDetailUiState())

    init {
        viewModelScope.launch {
            favorite.value = favorites.isFavorite("stop:${stopId.raw}")
        }
    }

    fun refresh() {
        transit.refresh(PollKey.Arrivals(stopId, routeId = routeIdValue))
    }

    fun toggleFavorite() {
        viewModelScope.launch {
            // 需要 StopSummary 名称:从最近一次 Ready 数据取
            val stop = (state.value.arrivals as? Realtime.Ready)?.data?.stop
            val summary = stop ?: io.allbus.core.model.StopSummary(stopId, "")
            favorites.toggleStop(summary)
            favorite.value = favorites.isFavorite("stop:${stopId.raw}")
        }
    }
}
