package io.allbus.core.plugin

import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.EngineKind
import io.allbus.core.backend.HostLogLevel
import io.allbus.core.backend.LoadedPlugin
import io.allbus.core.backend.NativeBackendFactory
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PluginEngine
import io.allbus.core.backend.PluginManifestParser
import io.allbus.core.backend.PluginSource
import io.allbus.core.backend.ProtocolCodec
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.SettingKind
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** 已安装的插件后端:manifest + TransitBackend 适配器 + 释放 native runtime 的能力。 */
class PluginInstall(
    val manifest: BackendManifest,
    val backend: TransitBackend,
    private val onClose: () -> Unit = {},
) : AutoCloseable {
    override fun close() = onClose()
}

/**
 * 插件装载器(ASSET 源,docs/plugin-authoring.md §1):
 * 读 plugin.json → 校验 manifest(协议族+major/minHostApi) → 分派:
 * - QUICKJS( transit 族):引擎加载 entry → 沙箱宿主函数 → [PluginBackend] 适配;
 * - NATIVE(原生协议族,如 allbus.gtfs):[NativeBackendFactory] 纯校验 → 可选 entry 作请求修饰钩子 → 工厂构造
 *   (纯声明式路径不创建 QuickJS runtime,docs/gtfs-native.md §6.2 I1)。
 * 配置合成:manifest settings 默认值 < configResolver(生产=DataStore 存储;测试=内联)。
 */
class PluginLoader(
    private val engine: PluginEngine,
    private val contentReader: PluginContentReader,
    private val httpClient: HttpClient,
    private val codec: ProtocolCodec = ProtocolCodec(),
    /** 每后端已存配置(明文 values + 按名的 secrets)。 */
    private val configResolver: suspend (BackendManifest) -> ProviderConfig = { ProviderConfig() },
    /** 原生协议族工厂(缺省空 = 宿主未启用任何原生族,现有行为不变)。 */
    private val nativeFactories: List<NativeBackendFactory> = emptyList(),
) {

    /** 装载内置 ASSET 插件包(ref = 包目录名,资产路径 plugins/<ref>/)。失败返回 Parse 错误,不抛。 */
    suspend fun loadAsset(ref: String): TransitOutcome<PluginInstall> =
        load(PluginSource(PluginSource.SourceKind.ASSET, ref))

    /** 装载 SAF 安装到 files/plugins/<ref>/ 的插件包。 */
    suspend fun loadFile(ref: String): TransitOutcome<PluginInstall> =
        load(PluginSource(PluginSource.SourceKind.FILE, ref))

    /**
     * 只读取并解析 manifest,不执行插件代码。用于协议/API 不兼容时
     * 仍能在设置页展示 Disabled 原因(而不是直接消失)。
     */
    suspend fun peekManifest(source: PluginSource): TransitOutcome<BackendManifest> {
        val manifestJson = try {
            contentReader.readText(source, "plugin.json")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return TransitOutcome.Err(TransitError.Parse("插件包不存在(${source.ref}): ${e.message}"))
        }
        val manifestObj = try {
            Json.parseToJsonElement(manifestJson) as JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return TransitOutcome.Err(TransitError.Parse("plugin.json 不可解析(${source.ref}): ${e.message}"))
        }
        return PluginManifestParser().parse(manifestObj)
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod") // 加载流水线:读取→校验→装配,顺序执行
    private suspend fun load(source: PluginSource): TransitOutcome<PluginInstall> {
        val ref = source.ref
        val manifestJson = try {
            contentReader.readText(source, "plugin.json")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return TransitOutcome.Err(TransitError.Parse("插件包不存在($ref): ${e.message}"))
        }
        val manifestObj = try {
            Json.parseToJsonElement(manifestJson) as JsonObject
        } catch (e: CancellationException) {
            throw e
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
        // 协议族+major 不匹配时不得执行插件代码(即使后续协商会 Disabled);
        // 未知族 → NATIVE → 无工厂必然 Parse,永不执行任何 JS
        val family = manifest.protocol.substringBefore('/')
        val hostMajor = Negotiation.HOST_PROTOCOLS[family]
        if (hostMajor == null || manifest.protocol.substringAfterLast('/') != hostMajor.toString()) {
            return TransitOutcome.Err(
                TransitError.Parse(
                    "协议版本 ${manifest.protocol} 不受支持(宿主: ${Negotiation.HOST_PROTOCOLS.entries.joinToString { (f, m) -> "$f/$m" }})",
                ),
            )
        }
        val stored = try {
            configResolver(manifest)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return TransitOutcome.Err(TransitError.Parse("读取插件配置失败(${manifest.id.raw}): ${e.message}"))
        }
        val secretKeys = manifest.settings.filter { it.kind == SettingKind.SECRET }.map { it.key }.toSet()
        val passwordKeys = manifest.settings.filter { it.kind == SettingKind.PASSWORD }.map { it.key }.toSet()
        val defaults = manifest.settings.mapNotNull { s -> s.default?.let { s.key to it } }.toMap()
        val values = defaults.filterKeys { it !in secretKeys && it !in passwordKeys } + stored.values
        // SECRET 只给 host.crypto;PASSWORD 会进插件 config(登录表单)
        val secrets = defaults.filterKeys { it in secretKeys } + stored.secrets
        val configSecrets = defaults.filterKeys { it in passwordKeys } + stored.configSecrets
        // 必填校验:三类配置合并后仍缺 required → 拒绝装载(设置页引导用户填写)
        val available = values + secrets + configSecrets
        val missing = manifest.settings
            .filter { it.required }
            .filter { available[it.key].isNullOrBlank() }
            .map { it.key }
        if (missing.isNotEmpty()) {
            // 不拒载:否则插件既不在 Active 列表、设置页也无法渲染配置表单,
            // 用户永远无法补全。装载后用空配置,请求会以 auth/parse 失败提示补配置。
            LOGGER.warning("插件 ${manifest.id.raw} 缺少必填设置: ${missing.joinToString(",")};仍装载")
        }
        val config = ProviderConfig(values = values, secrets = secrets, configSecrets = configSecrets)
        // NATIVE 分派:工厂纯校验 → 可选 entry 作请求修饰钩子(独立 runtime,无 op 派发) → 工厂构造
        if (manifest.engine == EngineKind.NATIVE) {
            val factory = nativeFactories.firstOrNull { it.protocolFamily == family }
                ?: return TransitOutcome.Err(TransitError.Parse("协议 $family 无可用原生驱动(${manifest.id.raw})"))
            factory.validate(manifest).let { parsed ->
                if (parsed is TransitOutcome.Err) return TransitOutcome.Err(parsed.error)
            }
            var hookPlugin: LoadedPlugin? = null
            return try {
                val hook = manifest.entry?.let { entry ->
                    // 钩子脚本的宿主函数面与 transit 插件同栈(net 白名单/crypto/log);无 op 派发
                    val host = SandboxHostFunctions.forManifest(
                        manifest = manifest,
                        httpClient = httpClient,
                        secrets = config.secrets,
                        logSink = ::log,
                    )
                    engine.load(source, manifest, host).also { hookPlugin = it }
                }
                val hooked = hook?.let { JsRequestHook(it) }
                when (val created = factory.create(manifest, config, hooked)) {
                    is TransitOutcome.Ok -> TransitOutcome.Ok(
                        PluginInstall(manifest, created.value) {
                            hookPlugin?.close()
                            // GTFS 后端 = 释放索引内存 + 后续调用 Err(Network("后端已停用"))
                            val closeable = created.value as? AutoCloseable
                            if (closeable != null) {
                                try {
                                    closeable.close()
                                } catch (_: Exception) {
                                }
                            }
                        },
                    )
                    is TransitOutcome.Err -> TransitOutcome.Err(created.error)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                hookPlugin?.close()
                TransitOutcome.Err(TransitError.Parse("原生后端装载失败($ref): ${e.message}"))
            }
        }
        val host = SandboxHostFunctions.forManifest(
            manifest = manifest,
            httpClient = httpClient,
            secrets = config.secrets,
            logSink = ::log,
        )
        return try {
            val plugin = engine.load(source, manifest, host)
            TransitOutcome.Ok(
                PluginInstall(manifest, PluginBackend(plugin, manifest, codec, config)) { plugin.close() },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TransitOutcome.Err(TransitError.Parse("插件装载失败($ref): ${e.message}"))
        }
    }

    private fun log(level: HostLogLevel, message: String) {
        LOGGER.log(
            when (level) {
                HostLogLevel.DEBUG -> java.util.logging.Level.FINE
                HostLogLevel.INFO -> java.util.logging.Level.INFO
                HostLogLevel.WARN -> java.util.logging.Level.WARNING
                HostLogLevel.ERROR -> java.util.logging.Level.SEVERE
            },
            message,
        )
    }

    private companion object {
        val LOGGER: java.util.logging.Logger = java.util.logging.Logger.getLogger("AllBus.Plugin")
    }
}
