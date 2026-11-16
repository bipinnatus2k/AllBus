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
            "--port" -> args[i + 1].toIntOrNull()?.let { port = it }
            "--host" -> host = args[i + 1]
            "--latency" -> args[i + 1].toLongOrNull()?.let { latencyMs = it }
        }
        i += 2
    }

    val state = MockState()
    val fixtures = FixtureStore()

    println("AllBus mock transit API v1 on http://$host:$port (fault knobs: POST /__control)")
    embeddedServer(CIO, port = port, host = host) {
        mockServerModule(state, fixtures, latencyMs)
    }.start(wait = true)
}
