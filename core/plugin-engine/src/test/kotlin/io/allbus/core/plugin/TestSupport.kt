package io.allbus.core.plugin

import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.PluginSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf

/** 从本模块测试资源(classpath <ref>/<path>,构建期自 :plugins:* 拷入)读取插件内容。
 * 注意:ClassLoader.getResourceAsStream 不剥离前导 "/",这里统一去掉。 */
fun classpathPluginReader(): PluginContentReader = PluginContentReader { source, path ->
    val resource = "${source.ref}/$path"
    Thread.currentThread().contextClassLoader.getResourceAsStream(resource)?.bufferedReader(Charsets.UTF_8)?.readText()
        ?: throw IllegalStateException("插件资源不存在: $resource")
}

/** 固定内容的读取器(内联插件用):plugin.json 返回固定 manifest,main.js 返回注入代码。 */
fun inlinePluginReader(
    code: String,
    path: String = "main.js",
    net: List<String> = emptyList(),
    settingsJson: String = "[]",
    protocol: String = Negotiation.HOST_PROTOCOL,
): PluginContentReader {
    val netJson = net.joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" }
    return PluginContentReader { _, p ->
        when (p) {
            "plugin.json" -> """
                {"id":"inline","name":"inline","version":"1.0.0","protocol":"$protocol",
                 "capabilities":["notices","route_catalog"],"net":[$netJson],"settings":$settingsJson,
                 "entry":"main.js","minHostApi":1}
            """.trimIndent()
            else -> code
        }
    }
}

/** 默认 mock HTTP 客户端:任何请求都 404(demo 插件不发网络;reference 测试自建引擎)。 */
fun mockHttpClient(): HttpClient = HttpClient(
    MockEngine { request ->
        respond(
            """{"error":"unexpected request: ${request.url}"}""",
            HttpStatusCode.NotFound,
            headersOf("Content-Type", "application/json"),
        )
    },
)

val ASSET_DEMO = PluginSource(PluginSource.SourceKind.ASSET, "demo")
