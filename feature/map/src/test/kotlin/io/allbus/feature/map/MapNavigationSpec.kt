package io.allbus.feature.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapNavigationSpec {

    @Test
    fun `local map assets and tile hosts are allowed`() {
        assertTrue(isAllowedMapNavigation("file:///android_asset/map/index.html"))
        assertTrue(isAllowedMapNavigation("file:///android_asset/map/leaflet.js"))
        assertTrue(isAllowedMapNavigation("https://tile.openstreetmap.org/12/3372/1553.png"))
        assertTrue(isAllowedMapNavigation("https://a.tile.openstreetmap.org/12/3372/1553.png"))
        assertTrue(
            isAllowedMapNavigation(
                "https://webrd01.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x=1&y=2&z=3",
            ),
        )
    }

    @Test
    fun `external and non https navigation is blocked`() {
        assertFalse(isAllowedMapNavigation("https://example.com"))
        assertFalse(isAllowedMapNavigation("https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"))
        assertFalse(isAllowedMapNavigation("http://tile.openstreetmap.org/12/3372/1553.png"))
        assertFalse(isAllowedMapNavigation("file:///data/data/io.allbus/files/secret.html"))
        assertFalse(isAllowedMapNavigation("javascript:alert(1)"))
    }

    @Test
    fun `localized js string literal is quoted and escaped`() {
        val literal = jsStringLiteral("地图\"瓦片\"\n失败")
        assertTrue(literal.startsWith("\""))
        assertTrue(literal.endsWith("\""))
        assertTrue(literal.contains("\\\""))
        assertTrue(literal.contains("\\n"))
    }
}
