package io.allbus.feature.alert

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.core.alerting.AlightAlert
import io.allbus.core.alerting.AlightAlertController
import io.allbus.core.alerting.AlightAlertRepository
import io.allbus.core.alerting.AlightAlertStatus
import io.allbus.core.alerting.AlightTriggerMode
import io.allbus.core.data.RouteRef
import io.allbus.core.data.SiteId
import io.allbus.core.data.TransitClient
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 下车提醒页的导航参数(工单 13;AppRoute.AlightAlert 的领域化副本)。
 * [alertId] 非空 = 打开已有提醒;[routeId] 等为线路详情带入的创建上下文。
 * 从设置页进入时两者皆空 → 页面解析最新 ACTIVE,否则最近一条历史 + 新建指引。
 */
data class AlightAlertArgs(
    val alertId: Long? = null,
    val routeId: String? = null,
    val directionId: String? = null,
    val vehicleId: String? = null,
    val boardingStopId: String? = null,
    val backendId: String? = null,
    val cityId: String? = null,
) {
    val site: SiteId? get() = SiteId.of(backendId, cityId)
    val hasCreationContext: Boolean get() = !routeId.isNullOrBlank()
}

/**
 * 下车提醒页 ViewModel(工单 13)。
 *
 * - 创建态:经 [TransitClient.route] 取方向站点表,经 [TransitClient.observeRouteRealtime] 取车辆,
 *   默认选离上车站最近的一辆,下车站只允许选上车站之后;点「开启」保存 ACTIVE 并切到行程态。
 * - 行程态:开关 / 提醒方式 / 阈值 / 震动 / 锁屏全部即时写回 [AlightAlertRepository]。
 *   写回前先 `byId` 取最新行再只 copy 页面可改字段,避免覆盖前台 Service 同时改写的
 *   `status` / `lastSeenAtMs`;页面写回自身用 [saveMutex] 串行化。
 * - 剩余提示:[hint] 为 WhileSubscribed 流,页面可见(收集)期间经 [AlightAlertController.observe]
 *   每 [pollIntervalMs] 轮询一次;离开页面/切到后台停止收集即取消轮询。
 * - 重新开启(已提醒/已结束 → ACTIVE)重置 createdAtMs = 当前时刻、lastSeenAtMs = null,
 *   避免旧创建时刻触发「车辆消失」超时。
 */
@Suppress("TooManyFunctions") // 页面动作按设计分组集中暴露(创建/开关/设置/删除),拆分只增加跳转成本
@OptIn(ExperimentalCoroutinesApi::class)
class AlightAlertViewModel(
    private val alerts: AlightAlertRepository,
    private val transit: TransitClient,
    private val args: AlightAlertArgs = AlightAlertArgs(),
    private val controller: AlightAlertController = AlightAlertController(transit),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val pollIntervalMs: Long = ALIGHT_HINT_POLL_INTERVAL_MS,
) : ViewModel() {

    private val hasCreationContext = args.hasCreationContext
    private val chosenAlertId = MutableStateFlow(args.alertId)
    private val editable = MutableStateFlow<EditableFields?>(null)
    private val storedAlerts = MutableStateFlow<List<AlightAlert>?>(null)
    private val creation = MutableStateFlow<CreationData?>(if (hasCreationContext) CreationData() else null)
    private val saveMutex = Mutex()
    private var creationJob: Job? = null
    private var effectiveSite: SiteId? = args.site

    init {
        viewModelScope.launch {
            alerts.all().collect { storedAlerts.value = it }
        }
        if (hasCreationContext) loadCreation()
    }

    val uiState: StateFlow<AlightAlertUiState> = combine(
        storedAlerts,
        chosenAlertId,
        editable,
        creation,
    ) { list, chosen, fields, creationData ->
        resolveUiState(list, chosen, fields, creationData)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlightAlertUiState.Loading)

    /** 当前行程的剩余提示;仅当页面订阅且提醒为 ACTIVE 时轮询。 */
    val hint: StateFlow<AlightHint> = selectedAlertFlow()
        .flatMapLatest { alert ->
            if (alert?.status == AlightAlertStatus.ACTIVE) pollHint(alert) else flowOf(AlightHint.Waiting)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlightHint.Waiting)

    // ── 创建流程 ────────────────────────────────────────────────────────────────

    private fun loadCreation() {
        creationJob?.cancel()
        creation.value = CreationData(loading = true)
        creationJob = viewModelScope.launch {
            val routeIdRaw = args.routeId?.takeIf { it.isNotBlank() }
            val routeId = routeIdRaw?.let { runCatching { RouteId(it) }.getOrNull() }
            if (routeId == null) {
                creation.value = CreationData(loading = false, loadError = CreationLoadError(invalidContext = true))
                return@launch
            }
            val site = effectiveSite ?: transit.primarySite()?.site
            effectiveSite = site
            val routeOutcome = if (site != null) transit.route(RouteRef(site, routeId)) else transit.route(routeId)
            val detail = when (routeOutcome) {
                is TransitOutcome.Ok -> routeOutcome.value
                is TransitOutcome.Err -> {
                    creation.value = CreationData(
                        loading = false,
                        loadError = CreationLoadError(error = routeOutcome.error),
                    )
                    return@launch
                }
            }
            val direction = resolveDirection(detail, args.directionId)
            val boarding = direction?.let { resolveBoardingStop(it, args.boardingStopId) }
            if (direction == null || boarding == null) {
                creation.value = CreationData(loading = false, loadError = CreationLoadError(invalidContext = true))
                return@launch
            }
            val alightOptions = alightStopOptions(direction, boarding.stopId)
            val defaultAlight = defaultAlightStop(alightOptions)
            creation.value = CreationData(
                loading = false,
                routeName = detail.route.name,
                directionId = direction.id.raw,
                boardingStop = boarding,
                alightStops = alightOptions,
                selectedAlightStopId = defaultAlight?.stopId?.raw,
                vehiclesLoading = true,
            )
            val realtimeFlow = if (site != null) {
                transit.observeRouteRealtime(RouteRef(site, routeId), direction.id)
            } else {
                transit.observeRouteRealtime(routeId, direction.id)
            }
            val settled = try {
                realtimeFlow.filter { it !is Realtime.Loading }.first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val vehicles = (settled as? Realtime.Ready)?.data?.vehicles.orEmpty()
            val current = creation.value ?: return@launch
            if (current.loading) return@launch
            creation.value = current.copy(
                vehicles = vehicles,
                selectedVehicleId = defaultAlightVehicle(vehicles, boarding.seq, args.vehicleId)?.vehicleId?.raw,
                vehiclesLoading = false,
            )
        }
    }

    private fun resolveDirection(detail: RouteDetail, directionIdRaw: String?): RouteDirection? {
        if (directionIdRaw.isNullOrBlank()) return detail.directions.firstOrNull()
        val directionId = runCatching { DirectionId(directionIdRaw) }.getOrNull() ?: return null
        return detail.direction(directionId)
    }

    private fun resolveBoardingStop(direction: RouteDirection, boardingStopIdRaw: String?): StopOnRoute? {
        val stopId = boardingStopIdRaw?.takeIf { it.isNotBlank() }
            ?.let { runCatching { StopId(it) }.getOrNull() }
            ?: return null
        return direction.stop(stopId)
    }

    fun retryCreation() {
        if (hasCreationContext) loadCreation()
    }

    fun selectVehicle(vehicleId: String) {
        creation.update { data ->
            if (data == null || data.vehicles.none { it.vehicleId.raw == vehicleId }) {
                data
            } else {
                data.copy(selectedVehicleId = vehicleId)
            }
        }
    }

    fun selectAlightStop(stopId: String) {
        creation.update { data ->
            if (data == null || data.alightStops.none { it.stopId.raw == stopId }) {
                data
            } else {
                data.copy(selectedAlightStopId = stopId)
            }
        }
    }

    /** 点「开启」:校验通过才落库 ACTIVE;保存后页面切到该行程。 */
    fun create() {
        val data = creation.value ?: return
        if (data.loading || data.loadError != null) return
        val routeIdRaw = args.routeId?.takeIf { it.isNotBlank() } ?: return
        val boarding = data.boardingStop ?: return
        val vehicle = data.vehicles.firstOrNull { it.vehicleId.raw == data.selectedVehicleId } ?: return
        val alight = data.alightStops.firstOrNull { it.stopId.raw == data.selectedAlightStopId } ?: return
        viewModelScope.launch {
            saveMutex.withLock {
                if (chosenAlertId.value != null) return@withLock
                val alert = AlightAlert(
                    site = effectiveSite,
                    routeId = routeIdRaw,
                    routeName = data.routeName,
                    directionId = data.directionId,
                    vehicleId = vehicle.vehicleId.raw,
                    boardingStopId = boarding.stopId.raw,
                    boardingStopName = boarding.name,
                    alightStopId = alight.stopId.raw,
                    alightStopName = alight.name,
                    mode = AlightTriggerMode.STOPS,
                    stopThreshold = DEFAULT_ALIGHT_STOP_THRESHOLD,
                    minuteThreshold = DEFAULT_ALIGHT_MINUTE_THRESHOLD,
                    vibrate = true,
                    showOnLockScreen = true,
                    createdAtMs = nowMs(),
                    status = AlightAlertStatus.ACTIVE,
                )
                chosenAlertId.value = alerts.save(alert)
            }
        }
    }

    // ── 行程开关 / 删除 ─────────────────────────────────────────────────────────

    /** 开关:开 = ACTIVE(已提醒/已结束则重置为新 ACTIVE);关 = finish(id)。 */
    fun setEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            saveMutex.withLock {
                val latest = alerts.byId(id) ?: return@withLock
                if (enabled) {
                    if (latest.status != AlightAlertStatus.ACTIVE) {
                        alerts.save(
                            latest.copy(
                                status = AlightAlertStatus.ACTIVE,
                                createdAtMs = nowMs(),
                                lastSeenAtMs = null,
                            ),
                        )
                    }
                } else if (latest.status == AlightAlertStatus.ACTIVE) {
                    alerts.finish(id)
                }
            }
        }
    }

    fun delete(id: Long) {
        if (chosenAlertId.value == id) chosenAlertId.value = null
        viewModelScope.launch {
            saveMutex.withLock { alerts.delete(id) }
        }
    }

    // ── 页面设置写回 ────────────────────────────────────────────────────────────

    fun setMode(id: Long, mode: AlightTriggerMode) {
        updateEditable(id) { it.copy(mode = mode) }
    }

    fun setStopThreshold(id: Long, threshold: Int) {
        if (threshold !in AlightStopThresholdOptions) return
        updateEditable(id) { it.copy(stopThreshold = threshold) }
    }

    fun setMinuteThreshold(id: Long, minutes: Int) {
        if (minutes !in AlightMinuteThresholdOptions) return
        updateEditable(id) { it.copy(minuteThreshold = minutes) }
    }

    fun setVibrate(id: Long, vibrate: Boolean) {
        updateEditable(id) { it.copy(vibrate = vibrate) }
    }

    fun setShowOnLockScreen(id: Long, show: Boolean) {
        updateEditable(id) { it.copy(showOnLockScreen = show) }
    }

    /**
     * 乐观更新 UI + 串行落库:落库时先 `byId` 取最新行,只覆盖页面可改字段,
     * 保留服务同时改写的 status / lastSeenAtMs / createdAtMs。
     */
    private fun updateEditable(id: Long, transform: (AlightAlert) -> AlightAlert) {
        val current = currentAlert(id) ?: return
        editable.value = EditableFields.from(transform(current))
        viewModelScope.launch {
            saveMutex.withLock {
                val latest = alerts.byId(id) ?: return@withLock
                val fields = editable.value?.takeIf { it.id == id } ?: return@withLock
                alerts.save(
                    latest.copy(
                        mode = fields.mode,
                        stopThreshold = fields.stopThreshold,
                        minuteThreshold = fields.minuteThreshold,
                        vibrate = fields.vibrate,
                        showOnLockScreen = fields.showOnLockScreen,
                    ),
                )
            }
        }
    }

    private fun currentAlert(id: Long): AlightAlert? {
        val repo = storedAlerts.value?.firstOrNull { it.id == id } ?: return null
        return mergeEditable(repo, editable.value)
    }

    private fun selectedAlertFlow(): Flow<AlightAlert?> = combine(
        storedAlerts,
        chosenAlertId,
        editable,
    ) { list, chosen, fields ->
        selectAlert(list, chosen)?.let { mergeEditable(it, fields) }
    }.distinctUntilChanged()

    private fun resolveUiState(
        list: List<AlightAlert>?,
        chosen: Long?,
        fields: EditableFields?,
        creationData: CreationData?,
    ): AlightAlertUiState {
        if (hasCreationContext && chosen == null) {
            val data = creationData ?: return AlightAlertUiState.Loading
            if (data.loading) return AlightAlertUiState.Loading
            data.loadError?.let {
                return AlightAlertUiState.Error(error = it.error, invalidContext = it.invalidContext)
            }
            val boarding = data.boardingStop ?: return AlightAlertUiState.Error(invalidContext = true)
            return AlightAlertUiState.Create(
                routeName = data.routeName,
                boardingStopName = boarding.name,
                boardingSeq = boarding.seq,
                alightStops = data.alightStops,
                selectedAlightStopId = data.selectedAlightStopId,
                vehicles = data.vehicles,
                selectedVehicleId = data.selectedVehicleId,
                vehiclesLoading = data.vehiclesLoading,
            )
        }
        if (chosen != null) {
            val all = list ?: return AlightAlertUiState.Loading
            val alert = all.firstOrNull { it.id == chosen } ?: return AlightAlertUiState.NotFound
            return AlightAlertUiState.Trip(mergeEditable(alert, fields))
        }
        val all = list ?: return AlightAlertUiState.Loading
        val alert = fallbackAlert(all) ?: return AlightAlertUiState.Empty
        return AlightAlertUiState.Trip(mergeEditable(alert, fields))
    }

    private fun selectAlert(list: List<AlightAlert>?, chosen: Long?): AlightAlert? {
        if (list == null) return null
        if (chosen != null) return list.firstOrNull { it.id == chosen }
        if (hasCreationContext) return null
        return fallbackAlert(list)
    }

    /** 设置页/无参数入口的默认展示:最新一条 ACTIVE;没有则最近一条历史。 */
    private fun fallbackAlert(list: List<AlightAlert>): AlightAlert? =
        list.filter { it.status == AlightAlertStatus.ACTIVE }.maxByOrNull { it.createdAtMs }
            ?: list.maxByOrNull { it.createdAtMs }

    private fun mergeEditable(alert: AlightAlert, fields: EditableFields?): AlightAlert {
        if (fields == null || fields.id != alert.id) return alert
        return alert.copy(
            mode = fields.mode,
            stopThreshold = fields.stopThreshold,
            minuteThreshold = fields.minuteThreshold,
            vibrate = fields.vibrate,
            showOnLockScreen = fields.showOnLockScreen,
        )
    }

    private fun pollHint(alert: AlightAlert): Flow<AlightHint> = flow {
        while (currentCoroutineContext().isActive) {
            val next = try {
                alightHint(controller.observe(alert))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AlightHint.Waiting
            }
            emit(next)
            delay(pollIntervalMs)
        }
    }

    private data class EditableFields(
        val id: Long,
        val mode: AlightTriggerMode,
        val stopThreshold: Int,
        val minuteThreshold: Int,
        val vibrate: Boolean,
        val showOnLockScreen: Boolean,
    ) {
        companion object {
            fun from(alert: AlightAlert) = EditableFields(
                id = alert.id,
                mode = alert.mode,
                stopThreshold = alert.stopThreshold,
                minuteThreshold = alert.minuteThreshold,
                vibrate = alert.vibrate,
                showOnLockScreen = alert.showOnLockScreen,
            )
        }
    }

    private data class CreationLoadError(
        val error: TransitError? = null,
        val invalidContext: Boolean = false,
    )

    private data class CreationData(
        val loading: Boolean = true,
        val loadError: CreationLoadError? = null,
        val routeName: String = "",
        val directionId: String = "",
        val boardingStop: StopOnRoute? = null,
        val alightStops: List<StopOnRoute> = emptyList(),
        val selectedAlightStopId: String? = null,
        val vehicles: List<BusOnRoute> = emptyList(),
        val selectedVehicleId: String? = null,
        val vehiclesLoading: Boolean = true,
    )
}
