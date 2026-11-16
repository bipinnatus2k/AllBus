package io.allbus.core.designsystem.semantic

import io.allbus.core.model.Capability
import io.allbus.core.model.TransitError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorBannerSpecTest {

    @Test
    fun `可重试错误_类别与重试建议`() {
        val network = errorBannerSpec(TransitError.Network())
        assertEquals(ErrorCategory.NETWORK, network.category)
        assertTrue(network.retryable)

        val backend = errorBannerSpec(TransitError.Backend("x"))
        assertEquals(ErrorCategory.BACKEND, backend.category)
        assertTrue(backend.retryable)
    }

    @Test
    fun `不可重试错误`() {
        assertTrue(!errorBannerSpec(TransitError.Auth()).retryable)
        assertEquals(ErrorCategory.AUTH, errorBannerSpec(TransitError.Auth()).category)
        assertEquals(ErrorCategory.PARSE, errorBannerSpec(TransitError.Parse("x")).category)
        assertEquals(ErrorCategory.EMPTY, errorBannerSpec(TransitError.Empty).category)
        assertEquals(ErrorCategory.UNSUPPORTED, errorBannerSpec(TransitError.Unsupported(Capability.NOTICES)).category)
    }
}
