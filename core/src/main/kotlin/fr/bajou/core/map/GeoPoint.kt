package fr.bajou.core.map

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/** A place on Earth, in degrees. */
data class GeoPoint(val latitude: Double, val longitude: Double) {
    init { require(latitude in -90.0..90.0 && longitude in -180.0..180.0) { "Not on Earth: $latitude, $longitude" } }

    fun distanceKm(other: GeoPoint): Double {
        val a = Math.toRadians(latitude)
        val b = Math.toRadians(other.latitude)
        val h = sin((b - a) / 2).pow(2) + cos(a) * cos(b) * sin(Math.toRadians(other.longitude - longitude) / 2).pow(2)
        return 2 * 6371.0 * asin(sqrt(h.coerceAtMost(1.0)))
    }

    /** Position on the flat map, where the world is a square of side 1. */
    val x get() = longitude / 360 + 0.5
    val y get() = 0.5 - ln(tan(PI / 4 + Math.toRadians(latitude.coerceIn(-MAX_LATITUDE, MAX_LATITUDE)) / 2)) / (2 * PI)

    companion object {
        /** The flat map stops here: the poles would be infinitely far. */
        const val MAX_LATITUDE = 85.05

        /** Null for impossible values, and for 0, 0, which cameras write when they do not know. */
        fun orNull(latitude: Double, longitude: Double): GeoPoint? =
            if (latitude in -90.0..90.0 && longitude in -180.0..180.0 && (latitude != 0.0 || longitude != 0.0)) GeoPoint(latitude, longitude) else null

        fun fromMap(x: Double, y: Double) = GeoPoint(
            Math.toDegrees(atan(sinh(PI * (1 - 2 * y.coerceIn(0.0, 1.0))))),
            ((x - Math.floor(x)) * 360 - 180).coerceIn(-180.0, 180.0),
        )

        /** Reads coordinates copied from another map: `48.8584, 2.2945`, `48°51'30"N 2°17'40"E`, or a link that holds them. */
        fun parse(text: String): GeoPoint? {
            val clean = text.trim()
            DEGREES.matchEntire(clean)?.let { m ->
                fun value(at: Int) = m.groupValues[at].toDouble() + (m.groupValues[at + 1].toDoubleOrNull() ?: 0.0) / 60 +
                    (m.groupValues[at + 2].replace(',', '.').toDoubleOrNull() ?: 0.0) / 3600
                val latitude = value(1) * if (m.groupValues[4].equals("S", true)) -1 else 1
                val longitude = value(5) * if (m.groupValues[8].uppercase() in listOf("W", "O")) -1 else 1
                return orNull(latitude, longitude)
            }
            val match = DECIMAL.matchEntire(clean) ?: FRENCH.matchEntire(clean) ?: LINK.find(clean) ?: return null
            val (latitude, longitude) = match.destructured
            return orNull(latitude.replace(',', '.').toDouble(), longitude.replace(',', '.').toDouble())
        }

        private val DECIMAL = Regex("""\(?([+-]?\d{1,2}(?:\.\d+)?)°?\s*[,;\s]\s*([+-]?\d{1,3}(?:\.\d+)?)°?\)?""")
        private val FRENCH = Regex("""([+-]?\d{1,2},\d+)\s*[;\s]\s*([+-]?\d{1,3},\d+)""")
        private val LINK = Regex("""(?:@|[?&](?:q|ll|query)=|geo:)([+-]?\d{1,2}\.\d+)(?:,|%2C)([+-]?\d{1,3}\.\d+)""")
        private const val SEXAGESIMAL = """(\d{1,3})\s*°\s*(?:(\d{1,2})\s*['’′]\s*)?(?:(\d{1,2}(?:[.,]\d+)?)\s*(?:"|”|″|'')\s*)?"""
        private val DEGREES = Regex("""$SEXAGESIMAL([NS])[\s,;]*$SEXAGESIMAL([EWO])""", RegexOption.IGNORE_CASE)
    }
}
