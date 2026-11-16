package io.allbus.feature.routedetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.PollKey
import io.allbus.core.data.TransitClient
import io.allbus.core.designsystem.semantic.stopRealtimeViews
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RouteDetailUiState(
    val detail: TransitOutcome<RouteDetail>? = null,
    val directionId: DirectionId? = null,
    val realtime: Realtime<RouteRealtime> = Realtime.Loading,
    val favorite: Boolean = false,
    val nowMs: Long = 0,
)

/** 线路详情 + 方向切换(flatMapLatest 免费取消旧轮询)+ 每站实时角标。 */
@OptIn(ExperimentalCoroutinesApi::class)
class RouteDetailViewModel(
    private val transit: TransitClient,
    private val history: HistoryRepository,
    private val favorites: FavoriteRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val routeId = RouteId(savedStateHandle.get<String>("routeId") ?: "")

    private val detail = MutableStateFlow<TransitOutcome<RouteDetail>?>(null)
    private val direction = MutableStateFlow<DirectionId?>(null)
    private val favorite = MutableStateFlow(false)
    private val now = MutableStateFlow(System.currentTimeMillis())

    private val realtime: StateFlow<Realtime<RouteRealtime>> = direction
        .flatMapLatest { d ->
            if (d == null) flowOf(Realtime.Loading) else transit.observeRouteRealtime(routeId, d)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Realtime.Loading)

    val state: StateFlow<RouteDetailUiState> = combine(detail, direction, realtime, favorite, now) { d, dir, rt, fav, nowMs ->
        RouteDetailUiState(detail = d, directionId = dir, realtime = rt, favorite = fav, nowMs = nowMs)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RouteDetailUiState())

    init {
        viewModelScope.launch {
            when (val outcome = transit.route(routeId)) {
                is TransitOutcome.Ok -> {
                    detail.value = outcome
                    direction.value = outcome.value.directions.firstOrNull()?.id
                    history.recordRoute(outcome.value.route)
                    favorite.value = favorites.isFavorite(routeFavoriteKey(outcome.value.route.id))
                }
                is TransitOutcome.Err -> detail.value = outcome
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(1_000)
                now.value = System.currentTimeMillis()
            }
        }
    }

    fun switchDirection(id: DirectionId) {
        direction.value = id
    }

    fun refresh() {
        direction.value?.let { transit.refresh(PollKey.Realtime(routeId, it)) }
    }

    fun toggleFavorite() {
        val d = detail.value?.getOrNull() ?: return
        viewModelScope.launch {
            favorites.toggleRoute(d.route)
            favorite.value = favorites.isFavorite(routeFavoriteKey(d.route.id))
        }
    }

    /** 有序站点 × 实时 join(纯函数 stopRealtimeViews)。 */
    fun timelineViews(detail: RouteDetail, dir: DirectionId?, rt: Realtime<RouteRealtime>) =
        stopRealtimeViews(
            direction = detail.directions.firstOrNull { it.id == dir } ?: detail.directions.first(),
            realtime = (rt as? Realtime.Ready)?.data,
        )
}

fun routeFavoriteKey(id: RouteId) = "route:${id.raw}"
