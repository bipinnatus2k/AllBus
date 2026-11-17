package io.allbus.tools.mockserver

import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer

/**
 * 入口:gradlew :tools:mockserver:run [--args:"--port 8080 --host 0.0.0.0 --latency 3000"]
 * --host 0.0.0.0 供局域网设备直连(他机 E2E);默认 127.0.0.1。
 */
fun main(args: Array<String>) {
    var port = 8080
    var host = "127.0.0.1"
    var latencyMs = 3_000L
    var i = 0
    while (i + 1 < args.size) {
        when (args[i]) {
            "--port" -> port = args[i + 1].toIntOrNull()?.takeIf { it in 1..65_535 }
                ?: error("--port 非法: ${args[i + 1]}")
            "--host" -> host = args[i + 1].takeIf { it.isNotBlank() }
                ?: error("--host 不能为空")
            "--latency" -> latencyMs = args[i + 1].toLongOrNull()?.takeIf { it >= 0 }
                ?: error("--latency 非法: ${args[i + 1]}")
            else -> error("未知参数: ${args[i]}")
        }
        i += 2
    }
    if (i < args.size) error("参数缺少值: ${args[i]}")

    val state = MockState()
    val fixtures = FixtureStore()

    println("AllBus mock transit API v1 on http://$host:$port (fault knobs: POST /__control)")
    embeddedServer(CIO, port = port, host = host) {
        mockServerModule(state, fixtures, latencyMs)
    }.start(wait = true)
}
