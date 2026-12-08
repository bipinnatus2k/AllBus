package io.allbus.feature.home

import io.allbus.core.designsystem.semantic.StopBadgeSpec
import io.allbus.core.model.StopId
import io.allbus.core.model.WheelchairAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 附近站点卡徽标:候选携带 GTFS 层级字段时显示,扁平数据不显示。 */
class NearbyBadgesSpec {

    @Test
    fun `附近候选_站台码_站牌号_无障碍徽标`() {
        val specs = nearbyBadgeSpecs(
            NearbyCandidate(
                stopId = StopId("S1"),
                name = "东广场",
                platformCode = "A",
                stopCode = "1001",
                wheelchair = WheelchairAccessibility.NOT_ACCESSIBLE,
            ),
        )
        assertEquals(
            listOf(
                StopBadgeSpec.Platform("A"),
                StopBadgeSpec.StopCode("1001"),
                StopBadgeSpec.Wheelchair(accessible = false),
            ),
            specs,
        )
    }

    @Test
    fun `扁平候选_无徽标`() {
        assertTrue(nearbyBadgeSpecs(NearbyCandidate(stopId = StopId("S1"), name = "东广场")).isEmpty())
    }
}
