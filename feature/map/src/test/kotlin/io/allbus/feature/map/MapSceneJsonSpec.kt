package io.allbus.feature.map

import io.allbus.core.model.GeoPoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapSceneJsonSpec {

    @Test
    fun `scene serializes documented fields and 6 decimal coordinate precision`() {
        val scene = MapScene(
            provider = MapTileProvider.AMAP,
            markers = listOf(
                MapMarker(
                    id = "stop:s1",
                    position = GeoPoint(39.910103499, 116.40374357),
                    kind = MarkerKind.STOP,
                    label = "天安门东",
                    highlighted = true,
                ),
                MapMarker(
                    id = "user",
                    position = GeoPoint(0.0000004, -0.0000004),
                    kind = MarkerKind.USER,
                ),
            ),
            polylines = listOf(
                MapPolyline(
                    listOf(
                        GeoPoint(39.9087123456, 116.3975123456),
                        GeoPoint(39.91, 116.4),
                    ),
                ),
            ),
            fitBounds = false,
            center = GeoPoint(39.9087, 116.3975),
            zoom = 16,
        )

        val root = Json.parseToJsonElement(scene.toJson()).jsonObject
        assertEquals(setOf("provider", "markers", "polylines", "fitBounds", "center", "zoom"), root.keys)
        assertEquals("AMAP", root.getValue("provider").jsonPrimitive.content)
        assertFalse(root.getValue("fitBounds").jsonPrimitive.boolean)
        assertEquals(16, root.getValue("zoom").jsonPrimitive.int)

        val markers = root.getValue("markers").jsonArray
        assertEquals(2, markers.size)
        val first = markers[0].jsonObject
        assertEquals(setOf("id", "lat", "lng", "kind", "label", "highlighted"), first.keys)
        assertEquals("stop:s1", first.getValue("id").jsonPrimitive.content)
        assertEquals(39.910103, first.getValue("lat").jsonPrimitive.double, 1e-9)
        assertEquals(116.403744, first.getValue("lng").jsonPrimitive.double, 1e-9)
        assertEquals("STOP", first.getValue("kind").jsonPrimitive.content)
        assertEquals("天安门东", first.getValue("label").jsonPrimitive.content)
        assertTrue(first.getValue("highlighted").jsonPrimitive.boolean)

        val second = markers[1].jsonObject
        assertEquals("user", second.getValue("id").jsonPrimitive.content)
        assertEquals("USER", second.getValue("kind").jsonPrimitive.content)
        assertTrue(second.getValue("label") is JsonNull)
        assertEquals(0.0, second.getValue("lat").jsonPrimitive.double, 0.0)
        assertEquals(0.0, second.getValue("lng").jsonPrimitive.double, 0.0)
        assertFalse(second.getValue("highlighted").jsonPrimitive.boolean)

        val polylines = root.getValue("polylines").jsonArray
        assertEquals(1, polylines.size)
        val line = polylines[0].jsonArray
        assertEquals(2, line.size)
        val point0 = line[0].jsonArray
        assertEquals(2, point0.size)
        assertEquals(39.908712, point0[0].jsonPrimitive.double, 1e-9)
        assertEquals(116.397512, point0[1].jsonPrimitive.double, 1e-9)
        val point1 = line[1].jsonArray
        assertEquals(39.91, point1[0].jsonPrimitive.double, 1e-9)
        assertEquals(116.4, point1[1].jsonPrimitive.double, 1e-9)

        val center = root.getValue("center").jsonObject
        assertEquals(39.9087, center.getValue("lat").jsonPrimitive.double, 1e-9)
        assertEquals(116.3975, center.getValue("lng").jsonPrimitive.double, 1e-9)
    }

    @Test
    fun `empty scene emits null center and empty arrays`() {
        val root = Json.parseToJsonElement(MapScene().toJson()).jsonObject

        assertEquals("OSM", root.getValue("provider").jsonPrimitive.content)
        assertTrue(root.getValue("markers").jsonArray.isEmpty())
        assertTrue(root.getValue("polylines").jsonArray.isEmpty())
        assertTrue(root.getValue("fitBounds").jsonPrimitive.boolean)
        assertTrue(root.getValue("center") is JsonNull)
        assertEquals(15, root.getValue("zoom").jsonPrimitive.int)
    }

    @Test
    fun `roundedCoord rounds to six decimals and normalizes negative zero`() {
        assertEquals(39.910103, roundedCoord(39.910103499), 0.0)
        assertEquals(116.403744, roundedCoord(116.40374357), 0.0)
        assertEquals(0.0, roundedCoord(-0.0000004), 0.0)
        assertEquals(0.0, roundedCoord(Double.NaN), 0.0)
    }
}
