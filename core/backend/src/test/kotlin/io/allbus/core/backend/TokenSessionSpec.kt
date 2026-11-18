package io.allbus.core.backend

import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenSessionSpec {

    @Test
    fun `有效token直用_acquire只调一次`() = runTest {
        val clock = MutableClock()
        var acquireCalls = 0
        val session = TokenSession(clock) {
            acquireCalls++
            TransitOutcome.Ok(TokenSession.TokenState("tok-1", validUntilMs = clock.nowMs + 60_000))
        }
        var blockCalls = 0
        val out = session.withToken { token ->
            blockCalls++
            assertEquals("tok-1", token)
            TransitOutcome.Ok("ok")
        }
        assertEquals("ok", out.getOrNull())
        session.withToken {
            blockCalls++
            TransitOutcome.Ok(Unit)
        } // 第二次:token 仍有效
        assertEquals(1, acquireCalls)
        assertEquals(2, blockCalls)
    }

    @Test
    fun `过期后重新获取`() = runTest {
        val clock = MutableClock()
        var acquireCalls = 0
        val session = TokenSession(clock) {
            acquireCalls++
            TransitOutcome.Ok(TokenSession.TokenState("tok-$acquireCalls", validUntilMs = clock.nowMs + 60_000))
        }
        val first = session.withToken { TransitOutcome.Ok(it) }
        assertEquals("tok-1", first.getOrNull())
        clock.advance(61_000)
        val second = session.withToken { TransitOutcome.Ok(it) }
        assertEquals("tok-2", second.getOrNull())
        assertEquals(2, acquireCalls)
    }

    @Test
    fun `block返回Auth_自愈一次重试`() = runTest {
        val clock = MutableClock()
        var acquireCalls = 0
        val session = TokenSession(clock) {
            acquireCalls++
            TransitOutcome.Ok(TokenSession.TokenState("tok-$acquireCalls"))
        }
        var blockCalls = 0
        val out = session.withToken { _ ->
            blockCalls++
            if (blockCalls == 1) TransitOutcome.Err(TransitError.Auth("token 过期")) else TransitOutcome.Ok("recovered")
        }
        assertEquals("recovered", out.getOrNull())
        assertEquals(2, acquireCalls)
        assertEquals(2, blockCalls)
    }

    @Test
    fun `自愈后再Auth_上抛Auth不循环`() = runTest {
        val clock = MutableClock()
        var acquireCalls = 0
        val session = TokenSession(clock) {
            acquireCalls++
            TransitOutcome.Ok(TokenSession.TokenState("tok"))
        }
        var blockCalls = 0
        val err = session.withToken { _ ->
            blockCalls++
            TransitOutcome.Err(TransitError.Auth("一直被拒"))
        }.errorOrNull()
        assertTrue(err is TransitError.Auth)
        assertEquals(2, acquireCalls) // 初始 + 自愈一次
        assertEquals(2, blockCalls)
    }

    @Test
    fun `acquire失败_错误透传且不调block`() = runTest {
        val clock = MutableClock()
        val session = TokenSession(clock) {
            TransitOutcome.Err(TransitError.Auth("登录失败"))
        }
        var blockCalls = 0
        val err = session.withToken {
            blockCalls++
            TransitOutcome.Ok(Unit)
        }.errorOrNull()
        assertTrue(err is TransitError.Auth)
        assertEquals(0, blockCalls)
    }

    @Test
    fun `并发调用_单飞刷新`() = runTest {
        val clock = MutableClock()
        var acquireCalls = 0
        val session = TokenSession(clock) {
            acquireCalls++
            TransitOutcome.Ok(TokenSession.TokenState("tok-$acquireCalls"))
        }
        val results = (1..5).map { async { session.withToken { TransitOutcome.Ok(it) } } }.awaitAll()
        assertEquals(5, results.size)
        assertTrue(results.all { it is TransitOutcome.Ok })
        assertEquals(1, acquireCalls)
    }

    @Test
    fun `并发调用_挂起中的acquire仍只执行一次`() = runTest {
        val clock = MutableClock()
        var acquireCalls = 0
        val session = TokenSession(clock) {
            acquireCalls++
            kotlinx.coroutines.delay(10)
            TransitOutcome.Ok(TokenSession.TokenState("tok-$acquireCalls"))
        }
        val results = (1..5).map { async { session.withToken { TransitOutcome.Ok(it) } } }.awaitAll()
        assertTrue(results.all { it is TransitOutcome.Ok })
        assertEquals(1, acquireCalls)
    }

    @Test
    fun `acquire失败_透传Network而不是Auth`() = runTest {
        val session = TokenSession(MutableClock()) {
            TransitOutcome.Err(TransitError.Network())
        }
        val err = session.withToken { TransitOutcome.Ok(Unit) }.errorOrNull()
        assertTrue(err is TransitError.Network)
        assertTrue(err!!.retryable)
    }
}
