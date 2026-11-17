package io.allbus.core.plugin

import io.allbus.core.backend.LoadedPlugin
import io.allbus.core.backend.RequestHook
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * gtfs 包 entry 钩子脚本 → [RequestHook] 桥(docs/gtfs-native.md §10)。
 * 钩子脚本经引擎引导契约注册 `allbus.gtfsAuth({ request })`,宿主以内部 op 名调用;
 * 信封 ok:true → data(修饰后的 {url, method, headers});error 信封或 JS 异常 → 归一异常,
 * 由壳捕获映射为 Err(Parse)(authFailed 重入语义由壳实现,不在此处)。
 */
class JsRequestHook(private val plugin: LoadedPlugin) : RequestHook {

    override suspend fun modifyRequest(request: JsonObject): JsonObject {
        val envelope = plugin.call(
            OP,
            buildJsonObject {
                put("v", 1)
                put("op", OP)
                put("q", request)
            },
        )
        val ok = (envelope["ok"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()
        if (ok != true) {
            val message = (envelope["error"] as? JsonObject)
                ?.get("message")?.let { it as? kotlinx.serialization.json.JsonPrimitive }?.content
            throw IllegalStateException("钩子脚本返回错误: ${message ?: "unknown"}")
        }
        return (envelope["data"] as? JsonObject) ?: request
    }

    companion object {
        /** 引擎引导脚本把 allbus.gtfsAuth.request 注册为该内部 op;插件作者不可见。 */
        const val OP = "gtfs_request_hook"
    }
}
