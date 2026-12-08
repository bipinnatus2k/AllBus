package io.allbus.feature.routedetail

import io.allbus.core.model.ReplacementStop
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TripModification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 临时改道横幅的数据门:无改道整块隐藏;有改道时给出标题/说明/替换站文案原料。 */
class RouteDetourBannerSpecTest {

    private fun modification(
        title: String? = "1路临时改道",
        description: String? = "因施工甩站",
        replacementNames: List<String> = listOf("南门", "东广场"),
        replaced: List<String> = listOf("S1"),
    ) = TripModification(
        id = "m1",
        title = title,
        description = description,
        replacedStopIds = replaced.map(::StopId),
        replacementStops = replacementNames.mapIndexed { i, name ->
            ReplacementStop(StopOnRoute(StopId("R$i"), name, i))
        },
    )

    @Test
    fun `无改道_横幅隐藏`() {
        assertNull(detourBannerSpec(emptyList()))
    }

    @Test
    fun `有改道_标题说明与替换站按序去重`() {
        val spec = detourBannerSpec(
            listOf(
                modification(replacementNames = listOf("南门", "东广场")),
                modification(title = null, description = null, replacementNames = listOf("南门")),
            ),
        )!!
        assertEquals("1路临时改道", spec.title)
        assertEquals("因施工甩站", spec.description)
        assertEquals(listOf("南门", "东广场"), spec.replacementStopNames)
        assertTrue(spec.replacedStopIds.isNotEmpty())
    }

    @Test
    fun `仅替换站无文案_仍展示默认标题原料`() {
        val spec = detourBannerSpec(listOf(modification(title = null, description = " ", replacementNames = listOf("南门"))))!!
        assertNull(spec.title)
        assertNull(spec.description) // 空白说明归一为 null
        assertEquals(listOf("南门"), spec.replacementStopNames)
    }
}
