package io.allbus.widget.glance.details

import io.allbus.core.model.Eta
import io.allbus.core.model.Realtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Worker 取数结果映射:确保 Realtime 不再被误当 TransitOutcome(回归 P0)。 */
class WidgetFetchSpec {

    private val snapshot = StopArrivals(StopSummary(StopId("s1"), "站"), emptyList())

    @Test
    fun `Ready maps to snapshot`() {
        val fetch = (Realtime.Ready(snapshot, fetchedAtMs = 1L) as Realtime<StopArrivals>).toWidgetFetch()
        assertTrue(fetch is WidgetFetch.Ready)
        assertEquals("s1", (fetch as WidgetFetch.Ready).snapshot.stop.id.raw)
    }

    @Test
    fun `Empty maps to empty`() {
        assertEquals(WidgetFetch.Empty, (Realtime.Empty as Realtime<StopArrivals>).toWidgetFetch())
    }

    @Test
    fun `retryable error asks WorkManager to retry`() {
        val fetch = (Realtime.Error(TransitError.Network(), null) as Realtime<StopArrivals>).toWidgetFetch()
        assertTrue((fetch as WidgetFetch.Failure).retryable)
    }

    @Test
    fun `parse error does not retry`() {
        val fetch = (Realtime.Error(TransitError.Parse(), null) as Realtime<StopArrivals>).toWidgetFetch()
        assertFalse((fetch as WidgetFetch.Failure).retryable)
    }
}
