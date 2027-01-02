package fr.bajou.core.map

import java.nio.ByteBuffer
import java.text.Normalizer
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/** A town or village. [region] is a French department, a state, a province... and can be empty. [name] and [region] are in French. */
data class Place(
    val name: String, val region: String, val countryCode: String, val point: GeoPoint, val population: Int,
    val englishName: String = name, val englishRegion: String = region,
)

/** The towns and villages of the world, largest first, bundled in the app. Source: GeoNames. */
class Places(bytes: ByteArray, english: String = "") {
    private val latitudes: IntArray
    private val longitudes: IntArray
    private val populations: IntArray
    private val regionOf: ShortArray
    private val regions: List<String>
    private val names: Lines
    private val keys: Lines

    /** Of every region, or nothing. */
    private val englishRegions: List<String>

    /** Only of the towns that have another name in French. */
    private val englishNames: Map<Int, String>

    init {
        val b = ByteBuffer.wrap(bytes)
        val count = b.int
        b.int
        fun ints() = IntArray(count).also { b.asIntBuffer().get(it); b.position(b.position() + 4 * count) }
        fun text() = ByteArray(b.int).also { b.get(it) }.toString(Charsets.UTF_8)
        latitudes = ints()
        longitudes = ints()
        populations = ints()
        regionOf = ShortArray(count).also { b.asShortBuffer().get(it); b.position(b.position() + 2 * count) }
        regions = text().split('\n')
        names = Lines(text(), count)
        keys = Lines(text(), count)
        englishRegions = english.substringBefore("\n\t\n").split('\n')
        englishNames = english.substringAfter("\n\t\n", "").lineSequence().filter { it.isNotEmpty() }.associate { it.substringBefore('\t').toInt() to it.substringAfter('\t') }
    }

    val size get() = names.size

    operator fun get(i: Int): Place {
        val region = regions[regionOf[i].toInt()]
        val name = names[i]
        return Place(
            name, region.drop(2), region.take(2), GeoPoint(latitudes[i] / 1e5, longitudes[i] / 1e5), populations[i],
            englishNames[i] ?: name, englishRegions.getOrNull(regionOf[i].toInt()).orEmpty().ifEmpty { region.drop(2) },
        )
    }

    /** Places whose name starts with [text], then those with a word that starts with it, largest first. */
    fun search(text: String, limit: Int = 20): List<Place> {
        val query = searchKey(text)
        if (query.isEmpty()) return emptyList()
        val found = LinkedHashSet<Int>()
        fun collect(prefix: String, start: String) {
            var at = if (start == "\n" && keys.text.startsWith(prefix)) 0 else keys.text.indexOf(start + prefix)
            while (at >= 0 && found.size < limit) {
                found += keys.lineAt(at + if (at == 0 && start == "\n") 0 else 1)
                at = keys.text.indexOf(start + prefix, at + 1)
            }
        }
        // An exact name comes first: "Pau" before "Paulista".
        collect("$query\n", "\n"); collect("$query|", "\n"); collect("$query\n", "|")
        val exact = found.sorted()
        found.clear()
        found += exact
        collect(query, "\n"); collect(query, "|"); collect(query, " ")
        return found.take(limit).map(::get)
    }

    /** The town at [point], or the closest one within [maxKm]. Null in the desert or at sea. */
    fun nearest(point: GeoPoint, maxKm: Double = 60.0): Place? {
        val latitude = point.latitude * 1e5
        val longitude = point.longitude * 1e5
        val narrowing = cos(Math.toRadians(point.latitude))
        var best = -1
        var bestScore = Double.MAX_VALUE
        val limit = maxKm / KM_PER_UNIT
        for (i in latitudes.indices) {
            val dy = latitudes[i] - latitude
            if (dy > limit || dy < -limit) continue
            var dx = longitudes[i] - longitude
            if (dx > 180e5) dx -= 360e5 else if (dx < -180e5) dx += 360e5
            val distance = hypot(dx * narrowing, dy) * KM_PER_UNIT
            if (distance > maxKm) continue
            // A large town spreads further around its center than a village.
            val score = distance - sqrt(populations[i] / (Math.PI * 8_000))
            if (score < bestScore) { bestScore = score; best = i }
        }
        return if (best < 0) null else get(best)
    }

    /** The most populated places inside a rectangle of the flat map, largest first. */
    fun within(left: Double, top: Double, right: Double, bottom: Double, limit: Int): List<Place> {
        val north = GeoPoint.fromMap(0.5, top).latitude * 1e5
        val south = GeoPoint.fromMap(0.5, bottom).latitude * 1e5
        val west = (left - 0.5) * 360e5
        val east = (right - 0.5) * 360e5
        val found = ArrayList<Place>(limit)
        for (i in latitudes.indices) {
            if (latitudes[i] > south && latitudes[i] < north && longitudes[i] > west && longitudes[i] < east) {
                found += get(i)
                if (found.size == limit) break
            }
        }
        return found
    }

    /** Many lines kept in one text, which is far lighter than one object per line. */
    private class Lines(val text: String, val size: Int) {
        private val starts = IntArray(size + 1).also { starts ->
            var at = 0
            for (i in 1 until size) { at = text.indexOf('\n', at) + 1; starts[i] = at }
            starts[size] = text.length + 1
        }

        operator fun get(i: Int) = text.substring(starts[i], starts[i + 1] - 1)
        fun lineAt(position: Int): Int = starts.binarySearch(position).let { if (it >= 0) it else -it - 2 }
    }

    companion object {
        private const val KM_PER_UNIT = 111.195 / 1e5

        /** Reads the bundled list. Slow the first time: not on the main thread. */
        fun bundled() = Places(resource("places.bin"), resource("english.txt").toString(Charsets.UTF_8))

        /** Same rule as `key` in `tools/map/build.py`: no accents, no capitals, words separated by spaces. */
        fun searchKey(text: String): String {
            val spelled = text.replace("œ", "oe").replace("Œ", "oe").replace("ß", "ss").replace('ø', 'o').replace('Ø', 'o').replace('ł', 'l').replace('Ł', 'l')
            return Normalizer.normalize(spelled, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT).replace(SEPARATORS, " ").trim()
        }

        private val MARKS = Regex("\\p{Mn}+")
        private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
    }
}
