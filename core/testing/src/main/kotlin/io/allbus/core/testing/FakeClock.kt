package io.allbus.core.testing

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** 可手动推进的假时钟(配合 kotlinx-coroutines-test 虚拟时间测试 TTL/过期/轮询)。 */
class FakeClock(var nowMs: Long = 1_700_000_000_000) : Clock() {
    override fun getZone(): ZoneId = ZoneId.of("UTC")
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = Instant.ofEpochMilli(nowMs)

    fun advance(ms: Long) {
        nowMs += ms
    }
}
