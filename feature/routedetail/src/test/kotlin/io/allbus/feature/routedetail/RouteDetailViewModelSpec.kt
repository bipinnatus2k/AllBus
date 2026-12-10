package io.allbus.feature.routedetail

import androidx.lifecycle.viewModelScope
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.HistoryRepository
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.TransitClient
import io.allbus.core.database.testing.FakeBrowseHistoryDao
import io.allbus.core.database.testing.FakeFavoriteDao
import io.allbus.core.database.testing.FakeSearchHistoryDao
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.FareQuery
import io.allbus.core.model.FareQuote
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.Page
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.testClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * RouteDetailViewModel:方向切换经 flatMapLatest 取消旧轮询(docs/architecture.md §11/§12)。
 * 站序/方向来自 [detail];实时快照按方向注入。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RouteDetailViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `loads detail and polls selected direction`() = runTest(dispatcher) {
        val calls = mutableMapOf<String, Int>()
        val fake = FakeBackend(
            fakeManifest(
                capabilities = setOf(Capability.ROUTE_DETAIL, Capability.ROUTE_REALTIME),
            ).copy(pollHintSeconds = mapOf(Capability.ROUTE_REALTIME to 1)),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.realtimeHandler = { routeId, directionId ->
            calls[directionId.raw] = (calls[directionId.raw] ?: 0) + 1
            TransitOutcome.Ok(realtime(routeId, directionId))
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
        )

        try {
            vm.state.test {
                val loaded = awaitUntil { it.detail is TransitOutcome.Ok<*> && it.realtime is Realtime.Ready }
                assertEquals("0", loaded.directionId?.raw)
                assertEquals("0", (loaded.realtime as Realtime.Ready<RouteRealtime>).data.directionId.raw)
                assertTrue(calls.getOrDefault("0", 0) >= 1)
                assertEquals(0, calls.getOrDefault("1", 0))

                vm.switchDirection(DirectionId("1"))
                awaitUntil {
                    it.directionId?.raw == "1" &&
                        (it.realtime as? Realtime.Ready<RouteRealtime>)?.data?.directionId?.raw == "1"
                }
                runCurrent()
                val oldDirectionCalls = calls.getOrDefault("0", 0)
                advanceTimeBy(5_000)
                runCurrent()
                // 旧方向轮询已被 flatMapLatest 取消,不再增长
                assertEquals(oldDirectionCalls, calls.getOrDefault("0", 0))
                assertTrue(calls.getOrDefault("1", 0) >= 1)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `fare quote loads for first to last stop and reloads on direction switch`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL, Capability.FARE_QUOTE)),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        val queries = mutableListOf<FareQuery>()
        fake.fareQuoteHandler = { q ->
            queries += q
            TransitOutcome.Ok(FareQuote(amount = 2.0, amountText = "2.00", currency = "CNY"))
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
        )

        try {
            vm.state.test {
                val loaded = awaitUntil { it.fareQuote != null }
                assertEquals(2.0, loaded.fareQuote!!.amount!!, 0.0001)
                assertEquals("s1", queries.single().fromStopId.raw)
                assertEquals("s2", queries.single().toStopId.raw)
                assertEquals("0", queries.single().directionId?.raw)

                vm.switchDirection(DirectionId("1"))
                awaitUntil { it.directionId?.raw == "1" && queries.size >= 2 }
                assertEquals("s2", queries[1].fromStopId.raw)
                assertEquals("s1", queries[1].toStopId.raw)
                assertEquals("1", queries[1].directionId?.raw)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `favorite toggles on route detail`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        val favorites = FakeFavoriteDao()
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(favorites, clock = { 7L }),
            routeId = RouteId("1"),
        )

        try {
            vm.state.test {
                awaitUntil { it.detail is TransitOutcome.Ok<*> }
                vm.toggleFavorite()
                awaitUntil { it.favorite }
                assertNotNull(favorites.items["route::1"])
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `favorite records selected stop and current direction`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        val favorites = FakeFavoriteDao()
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(favorites, clock = { 7L }),
            routeId = RouteId("1"),
        )

        try {
            vm.state.test {
                awaitUntil { it.detail is TransitOutcome.Ok<*> }
                vm.switchDirection(DirectionId("1"))
                vm.selectStop(StopId("s1"))
                vm.toggleFavorite()
                awaitUntil { it.favorite }
                val entity = favorites.items["route::1"]!!
                assertEquals("s1", entity.refStopId)
                assertEquals("1", entity.refDirectionId)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `favorite keeps selected stop across direction switch`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        val favorites = FakeFavoriteDao()
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(favorites, clock = { 7L }),
            routeId = RouteId("1"),
        )

        try {
            vm.state.test {
                awaitUntil { it.detail is TransitOutcome.Ok<*> }
                vm.switchDirection(DirectionId("1"))
                vm.toggleFavorite()
                awaitUntil { it.favorite }
                val entity = favorites.items["route::1"]!!
                // 自动选中的 s1 在反方向仍存在 → 随方向保留,不退回首站 s2
                assertEquals("s1", entity.refStopId)
                assertEquals("1", entity.refDirectionId)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `select stop keeps selection when tapped again`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
        )

        try {
            vm.state.test {
                awaitUntil { it.detail is TransitOutcome.Ok<*> }
                // 自动选中 s1;切换到 s2 后再点 s2,不应取消
                vm.selectStop(StopId("s2"))
                awaitUntil { it.selectedStopId == StopId("s2") }
                vm.selectStop(StopId("s2"))
                runCurrent()
                assertEquals(StopId("s2"), vm.state.value.selectedStopId)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `进入时无定位_自动选中首站`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
            location = FakeLocationProvider(null),
        )

        try {
            vm.state.test {
                val loaded = awaitUntil { it.detail is TransitOutcome.Ok<*> }
                assertEquals("s1", loaded.selectedStopId?.raw)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `进入时有定位_自动选中最近站`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        fake.detailHandler = { TransitOutcome.Ok(detailWithPositions()) }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
            // 定位点贴近 s2
            location = FakeLocationProvider(GeoPoint(30.0009, 120.0)),
        )

        try {
            vm.state.test {
                val loaded = awaitUntil { it.selectedStopId?.raw == "s2" }
                assertEquals("s2", loaded.selectedStopId?.raw)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `records browse history with selected stop on exit`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL)))
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        val browseDao = FakeBrowseHistoryDao()
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), browseDao),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
        )

        try {
            vm.state.test {
                awaitUntil { it.detail is TransitOutcome.Ok<*> }
                vm.selectStop(StopId("s2"))
                awaitUntil { it.selectedStopId == StopId("s2") }
                cancelAndIgnoreRemainingEvents()
            }
            // 进入不写历史;退出时写入当前方向 + 选中站
            assertTrue(browseDao.items.isEmpty())
            vm.recordHistoryOnExit()
            advanceUntilIdle()
            val entry = browseDao.items.single()
            assertEquals("route", entry.kind)
            assertEquals("1", entry.refId)
            assertEquals("s2", entry.refStopId)
            assertEquals("0", entry.refDirectionId)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `arrivals for selected stop follow selection`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL, Capability.STOP_ARRIVALS)),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.arrivalsHandler = { stopId, _, _ ->
            TransitOutcome.Ok(
                StopArrivals(
                    stop = StopSummary(stopId, "站"),
                    routes = listOf(
                        RouteArrivals(
                            route = RouteSummary(RouteId("1"), "1路"),
                            directionId = DirectionId("0"),
                            arrivals = listOf(Arrival(eta = Eta.In(5), stopsAway = 2)),
                        ),
                    ),
                ),
            )
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
        )

        try {
            vm.arrivalsForSelected.test {
                // 进入即自动选中首站,到站流随之启动
                val first = awaitUntil { it is Realtime.Ready<*> } as Realtime.Ready<*>
                assertEquals("s1", (first.data as StopArrivals).stop.id.raw)
                vm.selectStop(StopId("s2"))
                val ready = awaitUntil {
                    (it as? Realtime.Ready<*>)?.data?.let { d -> (d as StopArrivals).stop.id.raw } == "s2"
                } as Realtime.Ready<*>
                val arrival = (ready.data as StopArrivals).routes.single().arrivals.single()
                assertEquals(5, (arrival.eta as Eta.In).minutes)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `scoped notices 只保留命中当前线路的公告`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(
                capabilities = setOf(
                    Capability.ROUTE_DETAIL,
                    Capability.ROUTE_REALTIME,
                    Capability.NOTICES,
                    Capability.NOTICE_SCOPES,
                ),
            ),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.realtimeHandler = { routeId, directionId -> TransitOutcome.Ok(realtime(routeId, directionId)) }
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    listOf(
                        Notice(
                            id = "match",
                            title = "1路绕行",
                            body = "施工",
                            severity = NoticeSeverity.SEVERE,
                            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("1")))),
                        ),
                        Notice(
                            id = "other-route",
                            title = "2路公告",
                            body = "",
                            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("2")))),
                        ),
                        Notice(id = "global", title = "全局公告", body = ""),
                    ),
                ),
            )
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
        )
        try {
            vm.state.test {
                val loaded = awaitUntil { it.detail is TransitOutcome.Ok<*> && it.scopedNotices.isNotEmpty() }
                assertEquals(listOf("match"), loaded.scopedNotices.map { it.id })
                assertTrue(fake.noticesCalls >= 1)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    /** 审查修复(P3):route_type 型公告经 RouteSummary.routeTypeCode 命中(此前恒 null 漏公告)。 */
    @Test
    fun `scoped notices 按线路routeType命中`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(
                capabilities = setOf(
                    Capability.ROUTE_DETAIL,
                    Capability.ROUTE_REALTIME,
                    Capability.NOTICES,
                    Capability.NOTICE_SCOPES,
                ),
            ),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.realtimeHandler = { routeId, directionId -> TransitOutcome.Ok(realtime(routeId, directionId)) }
        fake.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    listOf(
                        Notice(
                            id = "bus-type",
                            title = "公交系统公告",
                            body = "影响全部公交线路",
                            scopes = listOf(NoticeScope(routeTypes = setOf(3))),
                        ),
                        Notice(
                            id = "subway-type",
                            title = "地铁公告",
                            body = "",
                            scopes = listOf(NoticeScope(routeTypes = setOf(1))),
                        ),
                    ),
                ),
            )
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
        )
        try {
            vm.state.test {
                val loaded = awaitUntil { it.detail is TransitOutcome.Ok<*> && it.scopedNotices.isNotEmpty() }
                // detail fixture 的线路 routeTypeCode=3(BUS):公交型命中,地铁型不命中
                assertEquals(listOf("bus-type"), loaded.scopedNotices.map { it.id })
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `未声明 NOTICE_SCOPES 的后端不加载场景公告`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(
                capabilities = setOf(
                    Capability.ROUTE_DETAIL,
                    Capability.ROUTE_REALTIME,
                    Capability.NOTICES,
                ),
            ),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.realtimeHandler = { routeId, directionId -> TransitOutcome.Ok(realtime(routeId, directionId)) }
        fake.noticesHandler = { _, _ ->
            error("未声明 NOTICE_SCOPES 时不应调用 notices")
        }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
        )
        try {
            vm.state.test {
                val loaded = awaitUntil {
                    it.detail is TransitOutcome.Ok<*> && it.realtime is Realtime.Ready
                }
                assertTrue(loaded.scopedNotices.isEmpty())
                assertEquals(0, fake.noticesCalls)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `notices 失败不阻塞详情与实时`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(
                capabilities = setOf(
                    Capability.ROUTE_DETAIL,
                    Capability.ROUTE_REALTIME,
                    Capability.NOTICES,
                    Capability.NOTICE_SCOPES,
                ),
            ),
        )
        fake.detailHandler = { TransitOutcome.Ok(detail()) }
        fake.realtimeHandler = { routeId, directionId -> TransitOutcome.Ok(realtime(routeId, directionId)) }
        fake.noticesHandler = { _, _ -> TransitOutcome.Err(io.allbus.core.model.TransitError.Network()) }
        val vm = RouteDetailViewModel(
            transit = client(fake),
            history = HistoryRepository(FakeSearchHistoryDao(), FakeBrowseHistoryDao()),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            routeId = RouteId("1"),
        )
        try {
            vm.state.test {
                val loaded = awaitUntil {
                    it.detail is TransitOutcome.Ok<*> && it.realtime is Realtime.Ready
                }
                assertTrue(loaded.scopedNotices.isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private suspend fun <T> ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    private fun detail(): RouteDetail = RouteDetail(
        route = RouteSummary(RouteId("1"), "1路", routeTypeCode = 3),
        directions = listOf(
            RouteDirection(
                id = DirectionId("0"),
                name = "去程",
                stops = listOf(
                    StopOnRoute(StopId("s1"), "站1", 0),
                    StopOnRoute(StopId("s2"), "站2", 1),
                ),
            ),
            RouteDirection(
                id = DirectionId("1"),
                name = "回程",
                stops = listOf(
                    StopOnRoute(StopId("s2"), "站2", 0),
                    StopOnRoute(StopId("s1"), "站1", 1),
                ),
            ),
        ),
    )

    /** 带坐标的方向:定位点 (30.0009,120.0) 离 s2(30.001,120.0) 约 11m,离 s1 约 111m。 */
    private fun detailWithPositions(): RouteDetail = RouteDetail(
        route = RouteSummary(RouteId("1"), "1路", routeTypeCode = 3),
        directions = listOf(
            RouteDirection(
                id = DirectionId("0"),
                name = "去程",
                stops = listOf(
                    StopOnRoute(StopId("s1"), "站1", 0, position = GeoPoint(30.002, 120.0)),
                    StopOnRoute(StopId("s2"), "站2", 1, position = GeoPoint(30.001, 120.0)),
                ),
            ),
        ),
    )

    private class FakeLocationProvider(private val point: GeoPoint?) : LocationProvider {
        override suspend fun lastKnownLocation(): GeoPoint? = point
    }

    private fun realtime(routeId: RouteId, directionId: DirectionId): RouteRealtime = RouteRealtime(
        routeId = routeId,
        directionId = directionId,
        vehicles = listOf(
            BusOnRoute(
                vehicleId = VehicleId("v-${directionId.raw}"),
                atStopSeq = 0,
                status = VehicleStatus.MOVING,
            ),
        ),
    )

    private fun client(backend: FakeBackend): TransitClient = testClient(backend)
}
