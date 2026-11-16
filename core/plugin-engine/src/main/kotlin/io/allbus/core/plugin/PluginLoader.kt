package io.allbus.core.plugin

import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PluginEngine
import io.allbus.core.backend.PluginManifestParser
import io.allbus.core.backend.PluginSource
import io.allbus.core.backend.ProtocolCodec
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** 已安装的插件后端:manifest + TransitBackend 适配器。 */
class PluginInstall(
    val manifest: BackendManifest,
    val backend: TransitBackend,
)

/**
 * 插件装载器(ASSET 源,docs/plugin-authoring.md §1):
 * 读 plugin.json → 校验 manifest(minHostApi) → 引擎加载 entry → 沙箱宿主函数 → [PluginBackend] 适配。
 * 配置合成:manifest settings 默认值 < configResolver(生产=DataStore 存储;测试=内联)。
 * FILE(SAF 安装)源的接线在 :feature:settings(P7),共用本装载器。
 */
class PluginLoader(
    private val engine: PluginEngine,
    private val contentReader: PluginContentReader,
    private val httpClient: HttpClient,
    private val codec: ProtocolCodec = ProtocolCodec(),
    /** 每后端已存配置(明文 values + 按名的 secrets)。 */
    private val configResolver: suspend (BackendManifest) -> ProviderConfig = { ProviderConfig() },
) {

    /** 装载 ASSET 插件包(ref = 包目录名,资产路径 plugins/<ref>/)。失败返回 Parse 错误,不抛。 */
    suspend fun loadAsset(ref: String): TransitOutcome<PluginInstall> {
        val source = PluginSource(PluginSource.SourceKind.ASSET, ref)
        val manifestJson = try {
            contentReader.readText(source, "plugin.json")
        } catch (e: Exception) {
            return TransitOutcome.Err(TransitError.Parse("插件包不存在($ref): ${e.message}"))
        }
        val manifestObj = try {
            Json.parseToJsonElement(manifestJson) as JsonObject
        } catch (e: Exception) {
            return TransitOutcome.Err(TransitError.Parse("plugin.json 不可解析($ref): ${e.message}"))
        }
        val parsed = PluginManifestParser().parse(manifestObj)
        val manifest = when (parsed) {
            is TransitOutcome.Ok -> parsed.value
            is TransitOutcome.Err -> return TransitOutcome.Err(parsed.error)
        }
        if (manifest.minHostApi > Negotiation.HOST_API) {
            return TransitOutcome.Err(
                TransitError.Parse("插件要求宿主 API ${manifest.minHostApi},当前 ${Negotiation.HOST_API}: ${manifest.id.raw}"),
            )
        }
        val stored = configResolver(manifest)
        val defaults = manifest.settings.mapNotNull { s -> s.default?.let { s.key to it } }.toMap()
        // 必填校验:合成后仍缺 required 且无值 → 拒绝装载(设置页引导用户填写)
        val missing = manifest.settings
            .filter { it.required }
            .filter { (defaults[it.key] ?: stored.values[it.key]).isNullOrBlank() }
            .map { it.key }
        if (missing.isNotEmpty()) {
            return TransitOutcome.Err(
                TransitError.Parse("缺少必填设置: ${missing.joinToString(",")}(${manifest.id.raw})"),
            )
        }
        val config = ProviderConfig(values = defaults + stored.values, secrets = stored.secrets)
        val host = SandboxHostFunctions.forManifest(manifest, httpClient, config.secrets)
        return try {
            val plugin = engine.load(source, manifest, host)
            TransitOutcome.Ok(PluginInstall(manifest, PluginBackend(plugin, manifest, codec, config)))
        } catch (e: Exception) {
            TransitOutcome.Err(TransitError.Parse("插件装载失败($ref): ${e.message}"))
        }
    }
}
