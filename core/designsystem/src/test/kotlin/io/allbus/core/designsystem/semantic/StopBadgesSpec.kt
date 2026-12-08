package io.allbus.core.designsystem.semantic

import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.WheelchairAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 站点徽标纯逻辑:有值才有徽标,UNKNOWN 不冒充无障碍状态。 */
class StopBadgesSpec {

    @Test
    fun `完整字段_三枚徽标`() {
        assertEquals(
            listOf(
                StopBadgeSpec.Platform("A"),
                StopBadgeSpec.StopCode("1001"),
                StopBadgeSpec.Wheelchair(accessible = true),
            ),
            stopBadgeSpecs(
                StopSummary(
                    id = StopId("S1"),
                    name = "东广场",
                    platformCode = "A",
                    stopCode = "1001",
                    wheelchairBoarding = WheelchairAccessibility.ACCESSIBLE,
                ),
            ),
        )
    }

    @Test
    fun `UNKNOWN与空白_无徽标`() {
        assertTrue(
            stopBadgeSpecs(
                StopSummary(
                    id = StopId("S1"),
                    name = "东广场",
                    platformCode = "",
                    stopCode = " ",
                    wheelchairBoarding = WheelchairAccessibility.UNKNOWN,
                ),
            ).isEmpty(),
        )
        assertEquals(
            listOf(StopBadgeSpec.Wheelchair(accessible = false)),
            stopBadgeSpecs(StopSummary(StopId("S2"), "市政府", wheelchairBoarding = WheelchairAccessibility.NOT_ACCESSIBLE)),
        )
    }
}
