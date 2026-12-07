package io.allbus.feature.settings

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import io.allbus.core.alerting.AlertRule
import io.allbus.core.alerting.AlertRuleRepository
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
import io.allbus.core.data.CityDirectory
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.model.Capability
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** SettingsViewModel:后端列表/激活切换 + 提醒规则 CRUD(docs/architecture.md §11/§12)。 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `lists negotiated backends and forwards activation`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val gateway = FakeSettingsGateway()
        val vm = SettingsViewModel(client(fake), AlertRuleRepository(FakeAlertRuleDao()), gateway)

        vm.uiState.test {
            var state = awaitItem()
            if (state.backends.isEmpty()) state = awaitItem()
            assertEquals(1, state.backends.size)
            assertTrue(state.backends.single() is BackendState.Active)
            assertEquals("fake.backend", state.activeId)
            assertEquals(1, state.pluginToggles.size)

            vm.activate("fake.backend")
            advanceUntilIdle()
            assertEquals("fake.backend", gateway.active)
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `city directory only loaded for backends declaring the capability`() = runTest(dispatcher) {
        val plain = FakeBackend(fakeManifest(id = "plain", capabilities = setOf(Capability.ROUTE_CATALOG)))
        val aggregator = FakeBackend(
            fakeManifest(
                id = "agg",
                capabilities = setOf(Capability.ROUTE_CATALOG, Capability.CITY_DIRECTORY),
            ),
        )
        val gateway = FakeSettingsGateway()
        gateway.directories = mapOf(
            "agg" to CityDirectory.Ready(listOf(io.allbus.core.model.CityInfo("034", "上海"))),
        )
        val vm = SettingsViewModel(client(plain, aggregator), AlertRuleRepository(FakeAlertRuleDao()), gateway)

        vm.uiState.test {
            var state = awaitItem()
            while (state.backends.size < 2) state = awaitItem()
            // 未声明能力的后端不进 map(渲染普通文本框),声明了才带目录
            assertEquals(setOf("agg"), state.cityDirectories.keys)
            val cities = (state.cityDirectories["agg"] as CityDirectory.Ready).cities
            assertEquals("上海", cities.single().name)
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `plugin toggle persists and reloads backends`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val gateway = FakeSettingsGateway()
        val vm = SettingsViewModel(client(fake), AlertRuleRepository(FakeAlertRuleDao()), gateway)

        vm.setPluginEnabled("io.allbus.demo", false)
        advanceUntilIdle()

        assertFalse(gateway.isPluginEnabled("io.allbus.demo"))
        assertEquals(1, gateway.reloads)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `saving config writes non-blank fields and reloads`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val gateway = FakeSettingsGateway()
        val vm = SettingsViewModel(client(fake), AlertRuleRepository(FakeAlertRuleDao()), gateway)
        val manifest = fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)).copy(
            settings = listOf(
                io.allbus.core.backend.SettingSpec("endpoint", "API", io.allbus.core.backend.SettingKind.ENDPOINT),
                io.allbus.core.backend.SettingSpec("password", "密码", io.allbus.core.backend.SettingKind.SECRET),
            ),
        )

        vm.saveConfig(manifest, mapOf("endpoint" to "http://localhost:8080", "password" to "pw"))
        advanceUntilIdle()

        assertEquals("http://localhost:8080", gateway.values["fake.backend" to "endpoint"])
        assertEquals("pw", gateway.values["fake.backend" to "password"])
        assertEquals(1, gateway.reloads)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `alert rules can be added toggled and deleted`() = runTest(dispatcher) {
        val repo = AlertRuleRepository(FakeAlertRuleDao())
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val vm = SettingsViewModel(client(fake), repo, FakeSettingsGateway())

        vm.addAlertRule("s1", "  ", 5)
        vm.addAlertRule(" ", null, 5) // 非法:空站点忽略
        vm.addAlertRule("s2", "1", 0) // 非法:提前量必须 > 0
        advanceUntilIdle()
        var rules = repo.rules().first()
        assertEquals(listOf("s1" to 5), rules.map { it.stopId to it.leadMinutes })
        assertEquals(null, rules.single().routeId)
        assertEquals(1L, rules.single().id)

        vm.setAlertEnabled(rules.single(), false)
        advanceUntilIdle()
        rules = repo.rules().first()
        assertFalse(rules.single().enabled)

        vm.deleteAlertRule(rules.single())
        advanceUntilIdle()
        assertTrue(repo.rules().first().isEmpty())
        vm.viewModelScope.cancel()
    }

    private fun client(vararg backends: FakeBackend): TransitClient {
        val clock = Clock.systemUTC()
        val poller = PollEngine(clock)
        val cache = RouteDetailCache(clock)
        val orchestrator = RealtimeOrchestrator(CapabilityResolver(cache), poller, clock)
        return TransitClient(
            registry = BackendRegistry(backends.toList()),
            orchestrator = orchestrator,
            detailCache = cache,
            poller = poller,
            selector = BackendSelector { null },
            clock = clock,
        )
    }
}

private class FakeSettingsGateway : BackendSettingsGateway {
    var active: String? = null
    private val enabled = mutableMapOf<String, Boolean>()
    val values = mutableMapOf<Pair<String, String>, String>()
    var reloads = 0

    override suspend fun activeBackendId(): String? = active

    override suspend fun setActiveBackendId(id: String) {
        active = id
    }

    override suspend fun isPluginEnabled(pluginId: String): Boolean = enabled[pluginId] ?: true

    override suspend fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        this.enabled[pluginId] = enabled
    }

    override suspend fun backendConfig(manifest: BackendManifest): ProviderConfig = ProviderConfig()

    override suspend fun setBackendValue(backendId: String, key: String, value: String, secret: Boolean) {
        values[backendId to key] = value
    }

    /** 默认 NotApplicable(单城市后端);聚合型后端用例可赋值覆盖。 */
    var directories: Map<String, CityDirectory> = emptyMap()

    override suspend fun cityDirectory(backendId: String): CityDirectory =
        directories[backendId] ?: CityDirectory.NotApplicable

    /** 「自动」解析结果;默认无法确定(null)。 */
    var autoCities: Map<String, String> = emptyMap()

    override suspend fun autoCity(backendId: String): String? = autoCities[backendId]

    override suspend fun reloadBackends() {
        reloads++
    }

    override suspend fun bundledPluginIds(): List<String> = listOf("io.allbus.demo")

    override suspend fun installPlugin(uri: android.net.Uri): Result<String> =
        Result.success("io.allbus.installed")
}

/** 内存版提醒规则 DAO(自增 id,Flow 立即发射)。 */
private class FakeAlertRuleDao : AlertRuleDao {
    val rules = mutableListOf<AlertRuleEntity>()
    private val state = MutableStateFlow<List<AlertRuleEntity>>(emptyList())
    private var nextId = 1L

    override fun enabledRules(): Flow<List<AlertRuleEntity>> = state.map { list -> list.filter { it.enabled } }

    override fun all(): Flow<List<AlertRuleEntity>> = state

    override suspend fun byId(id: Long): AlertRuleEntity? = rules.firstOrNull { it.id == id }

    override suspend fun upsert(rule: AlertRuleEntity): Long {
        val id = if (rule.id == 0L) nextId++ else rule.id
        val stored = rule.copy(id = id)
        rules.removeAll { it.id == id }
        rules += stored
        state.value = rules.toList()
        return id
    }

    override suspend fun delete(rule: AlertRuleEntity) {
        rules.removeAll { it.id == rule.id }
        state.value = rules.toList()
    }
}
