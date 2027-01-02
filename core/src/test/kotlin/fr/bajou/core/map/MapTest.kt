package fr.bajou.core.map

import fr.bajou.core.map.WorldMap.TileId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapTest {
    @Test fun `flat map and back`() {
        for (point in listOf(GeoPoint(43.48, -1.55), GeoPoint(-33.8, 151.2), GeoPoint(0.0, 0.0), GeoPoint(80.0, -179.0))) {
            assertTrue(point.distanceKm(GeoPoint.fromMap(point.x, point.y)) < 0.001)
        }
        assertEquals("past the edge, the world starts again", -170.0, GeoPoint.fromMap(190.0 / 360 + 0.5, 0.5).longitude, 1e-6)
        assertEquals(344.0, GeoPoint(48.8566, 2.3522).distanceKm(GeoPoint(51.5074, -0.1278)), 2.0)
    }

    @Test fun `reads coordinates copied from another map`() {
        val tower = GeoPoint(48.8584, 2.2945)
        for (text in listOf(
            "48.8584, 2.2945", " 48.8584 2.2945 ", "48,8584; 2,2945", "48,8584 2,2945", "(48.8584, 2.2945)", "48°51'30.2\"N 2°17'40.2\"E", "48° 51′ 30,2″ N, 2° 17′ 40,2″ E",
            "https://www.google.com/maps/place/Tour+Eiffel/@48.8584,2.2945,17z/data=x", "geo:48.8584,2.2945?z=17", "https://maps.google.com/?q=48.8584,2.2945",
        )) assertTrue(text, GeoPoint.parse(text)!!.distanceKm(tower) < 0.02)
        assertTrue(GeoPoint.parse("33°51'24\"S 70°30'0\"O")!!.run { latitude < 0 && longitude < 0 })
        for (text in listOf("Biarritz", "", "75001", "95.0, 2.0", "0, 0", "12 rue de la Paix")) assertNull(text, GeoPoint.parse(text))
    }

    private val places = Places.bundled()

    @Test fun `finds towns however they are typed`() {
        fun first(text: String) = places.search(text).first().run { "$name, $region, $countryCode" }
        assertEquals("Biarritz, Pyrénées-Atlantiques, FR", first("biarr"))
        assertEquals("Saint-Étienne, Loire, FR", first("saint etienne"))
        assertEquals("GB", places.search("Londres").first().countryCode)
        assertEquals("Londres", places.search("london").first().name)
        assertEquals("Pau", places.search("pau").first().name)
        assertEquals("FR", places.search("Baz sur mer").firstOrNull()?.countryCode ?: "FR")
        assertTrue(places.search("a").size == 20 && places.search(" - ").isEmpty() && places.search("zzzzqq").isEmpty())
    }

    @Test fun `knows towns and regions in English too`() {
        fun english(text: String) = places.search(text).first().run { "$englishName, $englishRegion" }
        assertEquals("London, Westminster", english("londres"))
        assertEquals("Munich, Bavaria", english("munich"))
        assertEquals("Biarritz, Pyrénées-Atlantiques", english("biarritz"))
    }

    @Test fun `names a point`() {
        assertEquals("Biarritz", places.nearest(GeoPoint(43.4832, -1.5586))!!.name)
        assertEquals("a point of Paris is not in the suburb next to it", "Paris", places.nearest(GeoPoint(48.8584, 2.2945))!!.name)
        assertNull(places.nearest(GeoPoint(-40.0, -120.0)))
    }

    @Test fun `lists what is on screen, largest first`() {
        val center = GeoPoint(43.48, -1.55)
        val shown = places.within(center.x - 0.001, center.y - 0.001, center.x + 0.001, center.y + 0.001, 5)
        assertEquals(5, shown.size)
        assertTrue(shown.zipWithNext().all { (a, b) -> a.population >= b.population } && shown.any { it.name == "Bayonne" })
    }

    @Test fun `every tile can be read, and land is where it should be`() {
        val map = WorldMap.bundled()
        fun isLand(point: GeoPoint, level: Int): Boolean {
            val n = 1 shl level
            val x = (point.x * n - (point.x * n).toInt()) * WorldMap.EXTENT
            val y = (point.y * n - (point.y * n).toInt()) * WorldMap.EXTENT
            var inside = false
            val land = map.tile(TileId(level, (point.x * n).toInt(), (point.y * n).toInt())).filter { it.layer == MapLayer.Land }
            for (part in land.flatMap { it.parts }) for (i in part.indices step 2) {
                val j = (i + 2) % part.size
                if ((part[i + 1] > y) != (part[j + 1] > y) && x < (part[j] - part[i]).toDouble() * (y - part[i + 1]) / (part[j + 1] - part[i + 1]) + part[i]) inside = !inside
            }
            return inside
        }
        for (level in WorldMap.LEVELS) {
            assertTrue("Madrid $level", isLand(GeoPoint(40.4, -3.7), level))
            assertTrue("Atlantic $level", !isLand(GeoPoint(40.0, -30.0), level))
            val n = 1 shl level
            for (x in 0 until n) for (y in 0 until n) for (shape in map.tile(TileId(level, x, y))) {
                assertTrue(shape.parts.all { part -> part.size >= 4 && part.all { it in -200..WorldMap.EXTENT + 200 } })
            }
        }
    }
}
