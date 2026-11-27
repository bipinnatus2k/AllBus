package io.allbus.core.plugin

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.HostFunctions
import io.allbus.core.backend.HostHttpRequest
import io.allbus.core.backend.HostHttpResponse
import io.allbus.core.backend.HostLogLevel
import io.allbus.core.backend.LoadedPlugin
import io.allbus.core.backend.PluginEngine
import io.allbus.core.backend.PluginSource
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put

/**
 * QuickJS 插件引擎(docs/architecture.md §5)。
 *
 * 每个插件一个独立 runtime + 单线程 dispatcher 封闭(QuickJS 非线程安全);
 * 宿主函数以 JSON 字符串桥接;插件崩溃/坏 JSON → 归一信封,不外抛。
 * JVM 桌面(单元测试)与 Android(设备)共用同一实现:
 * quickjs-kt 的 GMM 依赖在 JVM 项目解析为 desktop 变体(自解压 dll/so),在 Android 变体打包设备 .so。
 */
class QuickJsEngine(
    private val contentReader: PluginContentReader,
) : PluginEngine {

    override suspend fun load(
        source: PluginSource,
        manifest: BackendManifest,
        host: HostFunctions,
    ): LoadedPlugin {
        // QUICKJS 路径 manifest.entry 恒非空(parser 保证;NATIVE 可空路径不经本引擎)
        val entry = requireNotNull(manifest.entry) { "QUICKJS manifest 缺少 entry: ${manifest.id.raw}" }
        val code = contentReader.readText(source, entry)
        // 让文档中的 `manifest: require("./plugin.json")` 形式可用
        val manifestJson = runCatching { contentReader.readText(source, "plugin.json") }
            .getOrDefault("{}")
        return QuickJsLoadedPlugin.create(
            code = code,
            manifest = manifest,
            host = host,
            manifestJson = manifestJson,
        )
    }
}

class QuickJsLoadedPlugin private constructor(
    private val quickjs: QuickJs,
    private val dispatcher: CoroutineDispatcher,
    private val executor: ExecutorService,
    private val manifest: BackendManifest,
    private val requestSlot: RequestSlot,
) : LoadedPlugin {

    /** 待派发请求(插件单线程内串行读写):宿主绑定直传,避免每调用拼 JS 字符串字面量。 */
    private class RequestSlot {
        var pending: String? = null
    }

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun call(op: String, params: JsonObject): JsonObject = try {
        withContext(dispatcher) {
            // 请求 JSON 直接交给宿主绑定(__allbus_host.take_request),不再转义进 JS 源码
            requestSlot.pending = params.toString()
            val envelope: JsonObject = try {
                quickjs.evaluate<String>("await __allbus_call();", filename = "dispatch.js")
                    .let { json.parseToJsonElement(it) as JsonObject }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // quickjs-kt 的 unhandled-rejection 钩子会在插件 throw 时先行置入全局异常
                // (即使 JS catch 已处理并正常返回)——此时回读 JS 侧已写好的信封
                val stored = quickjs.evaluate<String>(
                    "await (async () => { return globalThis.__allbus_result === null ? 'null' : globalThis.__allbus_result; })();",
                    filename = "dispatch.js",
                )
                if (stored == "null") {
                    json.parseToJsonElement(
                        """{"v":1,"ok":false,"error":{"code":"parse","message":"插件引擎异常: ${e.message?.replace("\"", "'") ?: "unknown"}"}}""",
                    ) as JsonObject
                } else {
                    json.parseToJsonElement(stored) as JsonObject
                }
            }
            envelope
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // 引擎级崩溃(脚本异常逃逸/坏返回值)→ 归一为 parse 错误信封
        json.parseToJsonElement(
            """{"v":1,"ok":false,"error":{"code":"parse","message":"插件引擎异常: ${e.message?.replace("\"", "'") ?: "unknown"}"}}""",
        ) as JsonObject
    }

    override suspend fun evaluateRaw(script: String): String? = try {
        withContext(dispatcher) { quickjs.evaluate<String>("String($script)") }
    } catch (e: CancellationException) {
        throw e
    } catch (ignored: Exception) {
        // evaluateRaw 语义:脚本异常 → null(调用方按空结果处理)
        null
    }

    @Volatile
    private var closed = false

    override fun close() {
        if (closed) return
        synchronized(this) {
            if (closed) return
            closed = true
        }
        try {
            // 关闭任务排队到插件线程后立即返回:调用方可能是 Main(设置页 reloadBackends),
            // 在此等待会把插件卡死放大成 ANR。
            executor.execute {
                try {
                    if (!quickjs.isClosed) quickjs.close()
                } catch (_: Throwable) {
                    // 关闭失败不传播(幂等)
                }
            }
        } catch (_: RejectedExecutionException) {
            // executor 已关闭:无事可做
        } finally {
            executor.shutdown()
        }
        // 兜底:插件卡在原生执行时 5s 后强制中断线程,避免线程泄漏(不阻塞调用方)
        closeWatchdog.schedule({ executor.shutdownNow() }, CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    companion object {
        private const val CLOSE_TIMEOUT_SECONDS = 5L

        /** 关闭兜底调度:daemon 单线程,只在插件卡死时触发 shutdownNow。 */
        private val closeWatchdog: ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "quickjs-close-watchdog").apply { isDaemon = true }
            }

        /**
         * 创建 runtime 并完成三步初始化:绑定宿主函数 → 注入引擎引导脚本 → 执行插件代码(allbus.plugin 注册)。
         * 全程在插件专属单线程上。
         */
        suspend fun create(
            code: String,
            manifest: BackendManifest,
            host: HostFunctions,
            manifestJson: String = "{}",
        ): QuickJsLoadedPlugin {
            // QUICKJS 路径 manifest.entry 恒非空;NATIVE(entry=null)不经本引擎
            val entry = requireNotNull(manifest.entry) { "QUICKJS manifest 缺少 entry: ${manifest.id.raw}" }
            val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "quickjs-${manifest.id.raw}") }
            val dispatcher = executor.asCoroutineDispatcher()
            val requestSlot = RequestSlot()
            var runtime: QuickJs? = null
            try {
                val plugin = withContext(dispatcher) {
                    val quickjs = QuickJs.create(jobDispatcher = dispatcher)
                    runtime = quickjs
                    // 沙箱资源上限:内存 64MB、JS 栈 1MB,避免插件一次分配拖垮进程
                    quickjs.memoryLimit = 64L * 1024 * 1024
                    quickjs.maxStackSize = 1024L * 1024
                    quickjs.bindHostFunctions(host)
                    // 请求直传:JS 侧取走即清空,避免大对象经 JS 源码转义二次拷贝
                    quickjs.define("__allbus_host") {
                        function("take_request") {
                            requestSlot.pending.also { requestSlot.pending = null } ?: "{}"
                        }
                    }
                    quickjs.evaluate<Unit>(
                        "globalThis.__allbus_manifest_json = ${jsStringLiteral(manifestJson)};\n;undefined;\n",
                        filename = "manifest.js",
                    )
                    quickjs.evaluate<Unit>(ENGINE_BOOTSTRAP_JS + "\n;undefined;\n", filename = "engine-bootstrap.js")
                    quickjs.evaluate<Unit>(code + "\n;undefined;\n", filename = entry)
                    QuickJsLoadedPlugin(quickjs, dispatcher, executor, manifest, requestSlot)
                }
                return plugin
            } catch (e: Throwable) {
                // 加载失败也必须释放已创建的 native runtime,否则每次坏插件泄漏一个 runtime
                runCatching { runtime?.close() }
                executor.shutdownNow()
                throw e
            }
        }

        private fun QuickJs.defineHostBridge(host: HostFunctions) {
            define("__host") {
                asyncFunction("http_request") { args ->
                    val specJson = args.firstOrNull() as? String ?: "{}"
                    val response = host.httpRequest(parseSpec(specJson))
                    responseToJson(response)
                }
                function("log") { args ->
                    val level = (args.getOrNull(0) as? String) ?: "info"
                    val message = (args.getOrNull(1) as? String) ?: ""
                    host.log(level.toHostLevel(), message)
                    null
                }
                asyncFunction("hmac_sha256") { args ->
                    val secretName = args.getOrNull(0) as? String ?: ""
                    val text = args.getOrNull(1) as? String ?: ""
                    val bytes = host.hmacSha256(secretName, text.toByteArray(Charsets.UTF_8))
                    bytes.joinToString("") { "%02x".format(it) } // 小写 hex,与协议一致
                }
                function("now") {
                    host.now()
                }
            }
        }

        private fun QuickJs.bindHostFunctions(host: HostFunctions) {
            defineHostBridge(host)
        }

        private fun parseSpec(specJson: String): io.allbus.core.backend.HostHttpRequest {
            val obj = Json.parseToJsonElement(specJson) as? JsonObject
                ?: throw IllegalArgumentException("http.request 参数必须是对象")
            fun str(key: String): String? = (obj[key] as? JsonPrimitive)?.content
            fun long(key: String): Long? = (obj[key] as? JsonPrimitive)?.content?.toLongOrNull()
            val headers = (obj["headers"] as? JsonObject)?.entries?.associate { (k, v) ->
                k to ((v as? JsonPrimitive)?.content ?: "")
            } ?: emptyMap()
            return io.allbus.core.backend.HostHttpRequest(
                url = str("url") ?: throw IllegalArgumentException("http.request 缺少 url"),
                method = str("method") ?: "GET",
                headers = headers,
                body = str("body"),
                timeoutMs = long("timeoutMs"),
            )
        }

        private fun responseToJson(r: io.allbus.core.backend.HostHttpResponse): String =
            kotlinx.serialization.json.buildJsonObject {
                put("status", r.status)
                put(
                    "headers",
                    kotlinx.serialization.json.buildJsonObject {
                        r.headers.forEach { (k, v) -> put(k, v) }
                    },
                )
                put("body", r.body)
            }.toString()

        private fun String.toHostLevel(): io.allbus.core.backend.HostLogLevel = when (this) {
            "debug" -> io.allbus.core.backend.HostLogLevel.DEBUG
            "warn" -> io.allbus.core.backend.HostLogLevel.WARN
            "error" -> io.allbus.core.backend.HostLogLevel.ERROR
            else -> io.allbus.core.backend.HostLogLevel.INFO
        }

        /** JSON 字符串字面量 + U+2028/U+2029 转义(JSON 合法但 JS 字符串外的两个字符)。 */
        private fun jsStringLiteral(raw: String): String =
            JsonPrimitive(raw).toString()
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029")

        /**
         * 引导脚本:宿主对象桥(host.http/log/crypto/now)→ __host_* 全局函数;
         * allbus.plugin 注册表;__allbus_call 信封派发(含错误归一)。
         */
        internal const val ENGINE_BOOTSTRAP_JS = """
globalThis.__registry = null;
globalThis.require = function (path) {
  if (path === "./plugin.json" || path === "plugin.json") {
    return JSON.parse(globalThis.__allbus_manifest_json || "{}");
  }
  throw new Error("require 仅支持 ./plugin.json: " + path);
};
globalThis.allbus = {
  plugin: function (def) { globalThis.__registry = def; },
  // gtfs 包请求修饰钩子(docs/gtfs-native.md §10):allbus.gtfsAuth({ request })
  gtfsAuth: function (def) { globalThis.__gtfs_hook = def; }
};
globalThis.host = {
  http: {
    request: async function (spec) {
      var r = await __host.http_request(JSON.stringify(spec || {}));
      return JSON.parse(r);
    }
  },
  log: {
    debug: function (m) { __host.log("debug", String(m)); },
    info: function (m) { __host.log("info", String(m)); },
    warn: function (m) { __host.log("warn", String(m)); },
    error: function (m) { __host.log("error", String(m)); }
  },
  crypto: {
    hmacSha256: async function (secretName, text) {
      return await __host.hmac_sha256(String(secretName), String(text));
    }
  },
  now: function () { return __host.now(); }
};
globalThis.__allbus_result = null;
globalThis.__allbus_call = async function () {
  // 每个出口都把信封写入 __allbus_result:宿主在 quickjs-kt 的 unhandled-rejection
  // 保护(插件 throw 会先于 catch 触发宿主钩子)打断 evaluate 时,仍能回读结果。
  globalThis.__allbus_result = null;
  var req = JSON.parse(__allbus_host.take_request());
  // gtfs 请求修饰钩子的内部 op(宿主专用,插件作者不可见;docs/gtfs-native.md §10)
  if (req.op === "gtfs_request_hook") {
    if (!globalThis.__gtfs_hook || !globalThis.__gtfs_hook.request) {
      globalThis.__allbus_result = JSON.stringify({ v: 1, ok: false, error: { code: "parse", message: "gtfsAuth 未注册(entry 脚本未调用 allbus.gtfsAuth)" } });
      return globalThis.__allbus_result;
    }
    try {
      var hooked = await globalThis.__gtfs_hook.request(req.q || {});
      globalThis.__allbus_result = JSON.stringify({ v: 1, ok: true, data: hooked });
      return globalThis.__allbus_result;
    } catch (e) {
      globalThis.__allbus_result = JSON.stringify({ v: 1, ok: false, error: { code: "parse", message: String((e && e.message) || e) } });
      return globalThis.__allbus_result;
    }
  }
  var reg = globalThis.__registry;
  if (!reg || !reg.ops) {
    globalThis.__allbus_result = JSON.stringify({ v: 1, ok: false, error: { code: "parse", message: "插件未注册(allbus.plugin 未调用)" } });
    return globalThis.__allbus_result;
  }
  var handler = reg.ops[req.op];
  if (!handler) {
    globalThis.__allbus_result = JSON.stringify({ v: 1, ok: false, error: { code: "unsupported", message: "op 未实现: " + req.op } });
    return globalThis.__allbus_result;
  }
  try {
    var result = await handler({ v: req.v, op: req.op, q: req.q, config: req.config || {} });
    if (result && typeof result === "object") {
      if (result.ok === false) {
        globalThis.__allbus_result = JSON.stringify({ v: req.v, ok: false, error: result.error || { code: "parse", message: "ok=false 且缺少 error" } });
        return globalThis.__allbus_result;
      }
      if (result.ok === true && ("data" in result)) {
        globalThis.__allbus_result = JSON.stringify({ v: req.v, ok: true, data: result.data });
        return globalThis.__allbus_result;
      }
    }
    globalThis.__allbus_result = JSON.stringify({ v: req.v, ok: true, data: result });
    return globalThis.__allbus_result;
  } catch (e) {
    var code = "parse";
    var msg = null;
    var retryAfterMs = null;
    if (e && typeof e === "object" && e.code) {
      code = String(e.code);
      msg = e.message != null ? String(e.message) : null;
      retryAfterMs = e.retryAfterMs;
    } else {
      var m = (e && e.message) ? String(e.message) : String(e);
      if (m.indexOf("PLUGIN_ERROR:network:") === 0) { code = "network"; msg = m.slice(21); }
      else if (m.indexOf("PLUGIN_ERROR:timeout:") === 0) { code = "network"; msg = m.slice(21); }
      else if (m.indexOf("PLUGIN_ERROR:allowlist:") === 0) { code = "parse"; msg = m.slice(23); }
      else if (m.indexOf("PLUGIN_ERROR:invalid:") === 0) { code = "parse"; msg = m.slice(21); }
      else { msg = m; }
    }
    var err = { code: code, message: msg };
    if (retryAfterMs) { err.retryAfterMs = retryAfterMs; }
    globalThis.__allbus_result = JSON.stringify({ v: 1, ok: false, error: err });
    return globalThis.__allbus_result;
  }
};
"""
    }
}
