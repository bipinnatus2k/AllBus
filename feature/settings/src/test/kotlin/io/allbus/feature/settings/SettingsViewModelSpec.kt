package io.allbus.feature.settings

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.BackendSelector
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
        val vm = SettingsViewModel(client(fake), FakeAlertRuleDao(), gateway)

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
    fun `plugin toggle persists and reloads backends`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val gateway = FakeSettingsGateway()
        val vm = SettingsViewModel(client(fake), FakeAlertRuleDao(), gateway)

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
        val vm = SettingsViewModel(client(fake), FakeAlertRuleDao(), gateway)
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
        val dao = FakeAlertRuleDao()
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        val vm = SettingsViewModel(client(fake), dao, FakeSettingsGateway())

        vm.addAlertRule("s1", "  ", 5)
        vm.addAlertRule(" ", null, 5) // 非法:空站点忽略
        vm.addAlertRule("s2", "1", 0) // 非法:提前量必须 > 0
        advanceUntilIdle()

        assertEquals(listOf("s1" to 5), dao.rules.map { it.stopId to it.leadMinutes })
        assertEquals(null, dao.rules.single().routeId)
        assertEquals(1L, dao.rules.single().id)

        vm.setAlertEnabled(dao.rules.single(), false)
        advanceUntilIdle()
        assertFalse(dao.rules.single().enabled)

        vm.deleteAlertRule(dao.rules.single())
        advanceUntilIdle()
        assertTrue(dao.rules.isEmpty())
        vm.viewModelScope.cancel()
    }

    private fun client(backend: FakeBackend): TransitClient {
        val clock = Clock.systemUTC()
        val poller = PollEngine(clock)
        val cache = RouteDetailCache(clock)
        val orchestrator = RealtimeOrchestrator(CapabilityResolver(cache), poller, clock)
        return TransitClient(
            registry = BackendRegistry(listOf(backend)),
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

    override suspend fun reloadBackends() {
        reloads++
    }

    override fun bundledPluginIds(): List<String> = listOf("io.allbus.demo")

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
