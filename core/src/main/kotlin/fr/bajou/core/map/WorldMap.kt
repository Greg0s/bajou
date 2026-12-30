package fr.bajou.core.map

import java.io.ByteArrayInputStream
import java.io.DataInputStream

/** What is drawn on the map, in the order of the file built by `tools/map/build.py`. */
enum class MapLayer(val isArea: Boolean) {
    Land(true), Lake(true), Urban(true), River(false), Region(false), Country(false), Road(false), Highway(false)
}

/**
 * A map of the whole world bundled in the app, so that choosing a place needs no internet access.
 *
 * It is cut in square tiles, at three [LEVELS] of detail. At level n the world is 2^n tiles wide.
 */
class WorldMap(private val bytes: ByteArray) {
    data class TileId(val level: Int, val x: Int, val y: Int)

    /** [parts] holds outlines or lines as x, y, x, y... in units of 1/[EXTENT] of a tile. */
    class Shape(val layer: MapLayer, val parts: List<IntArray>)

    private class Range(val offset: Int, val size: Int)

    private val body: Int
    private val index = HashMap<TileId, Range>()

    init {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val count = input.readInt()
        repeat(count) {
            val id = TileId(input.readByte().toInt(), input.readShort().toInt(), input.readShort().toInt())
            index[id] = Range(input.readInt(), input.readInt())
        }
        body = 4 + count * 13
    }

    /** Empty in the middle of the sea. */
    fun tile(id: TileId): List<Shape> {
        val range = index[id] ?: return emptyList()
        var p = body + range.offset
        val end = p + range.size
        fun varint(): Int {
            var value = 0
            var shift = 0
            while (true) {
                val b = bytes[p++].toInt()
                value = value or ((b and 127) shl shift)
                if (b >= 0) return value
                shift += 7
            }
        }
        fun signed() = varint().let { (it ushr 1) xor -(it and 1) }
        val shapes = ArrayList<Shape>()
        while (p < end) {
            val layer = MapLayer.entries[bytes[p++].toInt()]
            shapes += Shape(layer, List(varint()) {
                var x = 0
                var y = 0
                IntArray(varint() * 2).also { part ->
                    for (i in part.indices step 2) { x += signed(); y += signed(); part[i] = x; part[i + 1] = y }
                }
            })
        }
        return shapes
    }

    companion object {
        const val EXTENT = 4096
        val LEVELS = listOf(1, 4, 7)

        /** Reads the bundled map. Slow the first time: not on the main thread. */
        fun bundled() = WorldMap(resource("world.bin"))
    }
}

/** By its full path: the release build can move this class to another package. */
internal fun resource(name: String): ByteArray =
    checkNotNull(WorldMap::class.java.getResourceAsStream("/fr/bajou/core/map/$name")) { "$name is not bundled" }.use { it.readBytes() }
