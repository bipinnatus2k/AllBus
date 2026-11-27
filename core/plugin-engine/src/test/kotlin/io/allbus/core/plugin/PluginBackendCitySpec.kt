package io.allbus.core.plugin

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.CITY_AUTO
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.LoadedPlugin
import io.allbus.core.backend.ProtocolCodec
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.model.Capability
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PluginBackend 的城市能力(docs/multi-backend.md §6.1/§7.1):
 * `city_directory` 请求不带 cityId;`withConfig` 切城市只覆盖目标键且不污染 SECRET。
 */
class PluginBackendCitySpec {

    /** 录制每次 call 的 params,并按需回放脚本化信封。 */
    private class RecordingPlugin(
        var responder: (String, JsonObject) -> JsonObject,
    ) : LoadedPlugin {
        val calls = mutableListOf<Pair<String, JsonObject>>()

        override suspend fun call(op: String, params: JsonObject): JsonObject {
            calls += op to params
            return responder(op, params)
        }

        override suspend fun evaluateRaw(script: String): String? = null

        override fun close() = Unit

        /** 末次调用里插件可见的 config 对象。 */
        fun lastConfig(): JsonObject = calls.last().second["config"]!!.jsonObject
    }

    private fun manifest(
        capabilities: Set<Capability> = setOf(Capability.ROUTE_CATALOG, Capability.CITY_DIRECTORY),
        cityParam: String? = "cityId",
    ) = BackendManifest(
        id = BackendId("agg"),
        name = "聚合后端",
        version = "1.0.0",
        protocol = "allbus.transit/1",
        engine = EngineKind.QUICKJS,
        capabilities = capabilities,
        cityParam = cityParam,
    )

    private fun config() = ProviderConfig(
        values = mapOf("cityId" to "034", "endpoint" to "http://x"),
        secrets = mapOf("apiKey" to "SECRET-VALUE"),
        configSecrets = mapOf("password" to "pw"),
    )

    private fun envelope(data: String) = JsonObject(
        mapOf(
            "v" to kotlinx.serialization.json.JsonPrimitive(1),
            "ok" to kotlinx.serialization.json.JsonPrimitive(true),
            "data" to kotlinx.serialization.json.Json.parseToJsonElement(data),
        ),
    )

    @Test
    fun `cityDirectory_请求q为空_不带cityId`() = runTest {
        val plugin = RecordingPlugin { _, _ ->
            envelope("""{"cities":[{"id":"034","name":"上海","lat":31.23,"lon":121.47}]}""")
        }
        val backend = PluginBackend(plugin, manifest(), ProtocolCodec(), config())
        val cities = (backend.cityDirectory() as TransitOutcome.Ok).value
        assertEquals("上海", cities.single().name)
        assertEquals(GeoPoint(31.23, 121.47), cities.single().center)
        // 契约:目录请求不得依赖 cityId(否则鸡生蛋)
        val (op, params) = plugin.calls.single()
        assertEquals("city_directory", op)
        val q = params["q"]!!.jsonObject
        assertTrue("q 必须为空: $q", q.isEmpty())
    }

    @Test
    fun `withConfig_只覆盖目标键_其余值不变`() = runTest {
        val plugin = RecordingPlugin { _, _ -> envelope("""{"routes":[]}""") }
        val original = PluginBackend(plugin, manifest(), ProtocolCodec(), config())
        val beijing = original.withConfig(mapOf("cityId" to "010"))

        beijing.routeCatalog(null)
        val seen = plugin.lastConfig()
        assertEquals("010", seen["cityId"]!!.jsonPrimitive.content)
        // 其它明文配置不受影响
        assertEquals("http://x", seen["endpoint"]!!.jsonPrimitive.content)
        // PASSWORD 走 configSecrets,也会进插件 config(登录表单需要原值)
        assertEquals("pw", seen["password"]!!.jsonPrimitive.content)
        // SECRET 永进 JS 堆——即便被误传进 overrides 也不得出现
        assertNull("SECRET 不得出现在 config", seen["apiKey"])
    }

    @Test
    fun `withConfig_共享同一runtime_不新建加载`() = runTest {
        val plugin = RecordingPlugin { _, _ -> envelope("""{"routes":[]}""") }
        val original = PluginBackend(plugin, manifest(), ProtocolCodec(), config())
        val other = original.withConfig(mapOf("cityId" to "010"))
        assertEquals("同一插件实例(共享 runtime)", plugin, other.plugin)
    }

    @Test
    fun `原实例不受withConfig影响`() = runTest {
        val plugin = RecordingPlugin { _, _ -> envelope("""{"routes":[]}""") }
        val original = PluginBackend(plugin, manifest(), ProtocolCodec(), config())
        original.withConfig(mapOf("cityId" to "010"))
        original.routeCatalog(null)
        assertEquals("034", plugin.lastConfig()["cityId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `overrides里的SECRET键_不写入values`() = runTest {
        val plugin = RecordingPlugin { _, _ -> envelope("""{"routes":[]}""") }
        val backend = PluginBackend(plugin, manifest(), ProtocolCodec(), config())
            // 调用方误把 SECRET 键当普通覆盖传入
            .withConfig(mapOf("apiKey" to "LEAK", "cityId" to "010"))
        backend.routeCatalog(null)
        val seen = plugin.lastConfig()
        assertNull("SECRET 不得被 overrides 注入 config", seen["apiKey"])
        assertEquals("010", seen["cityId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `目录错误按信封归一`() = runTest {
        val plugin = RecordingPlugin { _, _ ->
            JsonObject(
                mapOf(
                    "v" to kotlinx.serialization.json.JsonPrimitive(1),
                    "ok" to kotlinx.serialization.json.JsonPrimitive(false),
                    "error" to kotlinx.serialization.json.Json.parseToJsonElement("""{"code":"network"}"""),
                ),
            )
        }
        val backend = PluginBackend(plugin, manifest(), ProtocolCodec(), config())
        assertTrue((backend.cityDirectory() as TransitOutcome.Err).error is TransitError.Network)
    }

    @Test
    fun `自动哨兵_永不进入插件config`() = runTest {
        // P1 的 site 物化尚未实现:此时配置里可能存着 @auto,必须在进 JS 前剥除,
        // 否则插件会把 "@auto" 当城市 id 发给上游(docs/multi-backend.md §7.2)
        val plugin = RecordingPlugin { _, _ -> envelope("""{"routes":[]}""") }
        val autoConfig = ProviderConfig(
            values = mapOf("cityId" to CITY_AUTO, "endpoint" to "http://x"),
            configSecrets = mapOf("password" to CITY_AUTO),
        )
        PluginBackend(plugin, manifest(), ProtocolCodec(), autoConfig).routeCatalog(null)
        val seen = plugin.lastConfig()
        assertNull("cityId 的 @auto 必须被剥除", seen["cityId"])
        assertNull("configSecrets 的 @auto 同样剥除", seen["password"])
        // 其余配置照常注入
        assertEquals("http://x", seen["endpoint"]!!.jsonPrimitive.content)
    }
}
