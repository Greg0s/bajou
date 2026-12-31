package fr.bajou.core.compress

import fr.bajou.core.ExifBytes
import fr.bajou.core.details.Change
import fr.bajou.core.details.DetailsChange
import fr.bajou.core.details.blankXmp
import java.io.ByteArrayOutputStream

/**
 * Replaces only the main picture of a HEIC photo, the format of iPhones.
 *
 * A HEIC file is a table of items: the main picture, most of the time a grid of tiles, then the Exif data, the HDR gain map,
 * the depth map, the thumbnail. Only the tiles change. Every other item, and what the table says of it, is copied as it is.
 */
class HeicPhoto private constructor(private val file: ByteArray, private val top: List<Box>, private val table: Table) {
    val width: Int
    val height: Int
    val tileWidth: Int
    val tileHeight: Int

    /** How the new tiles must code their colors, so that nothing else in the file has to change. */
    val colors: H265.Colors

    private val tiles: List<Int>

    /** Place of the tiles' `hvcC` among the properties, from 1. */
    private val coding: Int

    init {
        val primary = table.primary
        val kind = table.types[primary]
        val used = table.properties[primary].orEmpty()
        if (kind == "grid") {
            val grid = data(primary)
            if (grid.size < 8) refuse("unusual grid")
            val wide = grid[1].toInt() and 1 != 0
            if (grid.size < if (wide) 12 else 8) refuse("unusual grid")
            width = get(grid, 4, if (wide) 4 else 2).toInt()
            height = get(grid, if (wide) 8 else 6, if (wide) 4 else 2).toInt()
            tiles = table.parts[primary].orEmpty()
            val columns = u8(grid, 3) + 1
            val rows = u8(grid, 2) + 1
            val size = tiles.map { size(it) }.distinct().singleOrNull() ?: refuse("tiles of several sizes")
            tileWidth = size.first
            tileHeight = size.second
            if (tiles.size != columns * rows || tiles.distinct().size != tiles.size) refuse("unusual grid")
            if (columns != (width + tileWidth - 1) / tileWidth || rows != (height + tileHeight - 1) / tileHeight) refuse("unusual grid")
        } else {
            tiles = listOf(primary)
            val size = size(primary)
            width = size.first
            height = size.second
            tileWidth = width
            tileHeight = height
        }
        if (tiles.any { table.types[it] != "hvc1" }) refuse("picture in $kind")
        if (tileWidth % 8 != 0 || tileHeight % 8 != 0 || tileWidth < 64 || tileHeight < 64) refuse("tiles of ${tileWidth}x$tileHeight")
        coding = tiles.map { tile -> table.properties[tile].orEmpty().filter { property(it).type == "hvcC" }.singleOrNull() }.distinct().singleOrNull()
            ?: refuse("tiles coded in several ways")
        val colors = H265.colors(content(property(coding))) ?: refuse("more than 8 bits per color")
        if (!colors.fullRange || colors.matrix !in KNOWN_MATRICES) refuse("other colors: $colors")
        this.colors = colors
        // Mirrored or cropped by the table: rare, and never tried.
        for (index in (used + tiles.flatMap { table.properties[it].orEmpty() }).distinct()) property(index).let { p ->
            if (p.type in setOf("imir", "clap")) refuse("${p.type} picture")
            if (p.type == "colr" && String(file, p.body, 4, Charsets.ISO_8859_1) == "nclx") {
                if (get(file, p.body + 8, 2).toInt() != colors.matrix || file[p.body + 10] >= 0) refuse("colors said in two ways")
            }
        }
    }

    val columns get() = (width + tileWidth - 1) / tileWidth

    /** What [replacePicture] keeps: everything but the tiles. */
    val bytesBesidesPicture get() = file.size - tiles.sumOf { table.places.getValue(it).size }

    /** The same photo, not turned: its pixels are then in the order of the tiles. */
    fun unturned(): ByteArray {
        val out = file.copyOf()
        for (index in table.properties[table.primary].orEmpty()) property(index).let { if (it.type == "irot") out[it.body] = 0 }
        return out
    }

    /** [streams] are H.265 pictures, one per tile, all written with the same parameters. */
    fun replacePicture(streams: List<ByteArray>, metadata: Metadata = Metadata.Keep): ByteArray {
        require(streams.size == tiles.size)
        val contents = LinkedHashMap<Int, ByteArray>()
        for (id in table.places.keys) contents[id] = if (id in tiles) H265.picture(streams[tiles.indexOf(id)]) else described(id, metadata)

        val configuration = box("hvcC", H265.configuration(streams[0]))
        // The gain map or the thumbnail may be coded with the same parameters as the tiles, and does not change.
        val shared = table.properties.any { (id, all) -> id !in tiles && coding in all }
        val properties = ByteArrayOutputStream()
        table.allProperties.forEachIndexed { i, p -> if (i + 1 == coding && !shared) properties.write(configuration) else properties.write(file, p.start, p.end - p.start) }
        if (shared) properties.write(configuration)
        val now = if (shared) table.allProperties.size + 1 else coding

        fun index(offsets: Map<Int, Int>): ByteArray {
            val children = ByteArrayOutputStream()
            for (child in table.children) when (child.type) {
                "iloc" -> children.write(places(contents, offsets))
                "idat" -> children.write(box("idat", inside(contents)))
                "iprp" -> {
                    val inner = ByteArrayOutputStream()
                    for (b in boxes(file, child.body, child.end)) inner.write(
                        when (b.type) { "ipco" -> box("ipco", properties.toByteArray()); "ipma" -> links(b, now); else -> file.copyOfRange(b.start, b.end) },
                    )
                    children.write(box("iprp", inner.toByteArray()))
                }
                else -> children.write(file, child.start, child.end - child.start)
            }
            return box("meta", file.copyOfRange(table.meta.body, table.meta.body + 4) + children.toByteArray())
        }
        // The size of the index does not depend on the offsets it holds.
        val outside = contents.filterKeys { !table.places.getValue(it).inside }
        val indexSize = index(emptyMap()).size
        val offsets = HashMap<Int, Int>()
        var at = 0
        var written = false
        for (b in top) when {
            b.type == "meta" -> at += indexSize
            b.type != "mdat" -> at += b.end - b.start
            !written -> { written = true; at += 8; for ((id, data) in outside) { offsets[id] = at; at += data.size } }
        }
        val out = ByteArrayOutputStream(at)
        written = false
        for (b in top) when {
            b.type == "meta" -> out.write(index(offsets))
            b.type != "mdat" -> out.write(file, b.start, b.end - b.start)
            !written -> { written = true; out.write(int(8 + outside.values.sumOf { it.size })); out.write("mdat".toByteArray()); outside.values.forEach(out::write) }
        }
        check(out.size() == at)
        return out.toByteArray()
    }

    /** First thing besides the picture that differs from what was expected in [written], or null. */
    fun findDifference(written: HeicPhoto, metadata: Metadata = Metadata.Keep): String? {
        if (width != written.width || height != written.height || tileWidth != written.tileWidth || tileHeight != written.tileHeight) return "size"
        fun others(p: HeicPhoto) = p.top.filter { it.type != "meta" && it.type != "mdat" }.map { p.file.copyOfRange(it.start, it.end).asList() } +
            p.table.children.filter { it.type !in setOf("iloc", "iprp", "idat") }.map { p.file.copyOfRange(it.start, it.end).asList() }
        if (others(this) != others(written)) return "table"
        if (tiles != written.tiles || table.places.keys != written.table.places.keys) return "items"
        for (id in table.types.keys) {
            fun links(p: HeicPhoto) = p.table.properties[id].orEmpty().map(p::property).filter { id !in tiles || it.type != "hvcC" }.map { p.file.copyOfRange(it.start, it.end).asList() }
            if (links(this) != links(written)) return "properties of ${table.types[id]}"
            if (id in table.places && id !in tiles && !described(id, metadata).contentEquals(written.data(id))) return "${table.types[id]}"
        }
        return null
    }

    /** The content of an item, without what [metadata] removes. */
    private fun described(id: Int, metadata: Metadata): ByteArray {
        val data = data(id)
        if (metadata == Metadata.Keep) return data
        if (top.any { it.type == "mpvd" }) refuse("motion video with its own date and place")
        return when (table.types[id]) {
            // The table says how to turn the picture: nothing useful is left in the Exif data.
            "Exif" -> if (metadata == Metadata.None) ByteArray(4) + EMPTY_EXIF else data.copyOf().also {
                val from = 4L + get(it, 0, 4)
                if (from + 8 > it.size) refuse("broken Exif data")
                ExifBytes(it, from.toInt(), it.size).removePlace()
            }
            "mime" -> {
                val place = blankXmp(String(data, Charsets.ISO_8859_1), DetailsChange(place = Change.Remove))
                (if (metadata == Metadata.None) place.replace(DESCRIPTIONS) { " ".repeat(it.value.length) } else place).toByteArray(Charsets.ISO_8859_1)
            }
            else -> data
        }
    }

    private fun property(index: Int) = table.allProperties.getOrNull(index - 1) ?: refuse("broken table")
    private fun content(b: Box) = file.copyOfRange(b.body, b.end)

    private fun size(id: Int): Pair<Int, Int> {
        val size = table.properties[id].orEmpty().map(::property).singleOrNull { it.type == "ispe" } ?: refuse("picture without a size")
        return get(file, size.body + 4, 4).toInt() to get(file, size.body + 8, 4).toInt()
    }

    private fun data(id: Int): ByteArray {
        val place = table.places[id] ?: refuse("empty item")
        val out = ByteArrayOutputStream(place.size)
        for (piece in place.pieces) out.write(file, piece.first, piece.last + 1 - piece.first)
        return out.toByteArray()
    }

    private fun inside(contents: Map<Int, ByteArray>) = ByteArrayOutputStream().also { out -> contents.filterKeys { table.places.getValue(it).inside }.values.forEach(out::write) }.toByteArray()

    /** The `iloc` box: each item in one piece, in the order of [contents]. */
    private fun places(contents: Map<Int, ByteArray>, offsets: Map<Int, Int>): ByteArray {
        val version = maxOf(if (table.places.values.any { it.inside }) 1 else 0, if (table.places.keys.any { it > 0xFFFF }) 2 else 0)
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(version.toByte(), 0, 0, 0, 0x44, 0))
        out.write(if (version == 2) int(contents.size) else short(contents.size))
        var within = 0
        for ((id, data) in contents) {
            val inside = table.places.getValue(id).inside
            out.write(if (version == 2) int(id) else short(id))
            if (version > 0) out.write(short(if (inside) 1 else 0))
            out.write(byteArrayOf(0, 0, 0, 1))
            out.write(int(if (inside) within.also { within += data.size } else offsets[id] ?: 0))
            out.write(int(data.size))
        }
        return box("iloc", out.toByteArray())
    }

    /** The `ipma` box, where the tiles use the property [now] instead of [coding]. */
    private fun links(b: Box, now: Int): ByteArray {
        val out = file.copyOfRange(b.start, b.end)
        eachLink(file, b) { id, at, long ->
            if (id !in tiles || (if (long) get(file, at, 2).toInt() and 0x7FFF else u8(file, at) and 0x7F) != coding) return@eachLink
            if (!long && now > 0x7F) refuse("full table")
            val to = at - b.start
            if (long) { out[to] = (out[to].toInt() and 0x80 or (now ushr 8)).toByte(); out[to + 1] = now.toByte() } else out[to] = (out[to].toInt() and 0x80 or now).toByte()
        }
        return out
    }

    internal class Box(val type: String, val start: Int, val body: Int, val end: Int)

    /** Where an item is. [inside] the table itself, or in the file. */
    internal class Place(val pieces: List<IntRange>, val inside: Boolean) { val size get() = pieces.sumOf { it.last + 1 - it.first } }

    internal class Table(
        val meta: Box, val children: List<Box>, val primary: Int,
        val types: Map<Int, String>, val places: Map<Int, Place>, val parts: Map<Int, List<Int>>,
        val allProperties: List<Box>, val properties: Map<Int, List<Int>>,
    )

    companion object {
        /** BT.709 and BT.601. Not said means BT.601. */
        private val KNOWN_MATRICES = setOf(1, 2, 5, 6)
        private val EMPTY_EXIF = byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, 0, 0, 0, 0, 0, 0)
        private val DESCRIPTIONS = Regex(
            """\b(?:xmp|exif|exifEX|tiff|photoshop|aux|dc|xmpMM|Iptc4xmpCore|Iptc4xmpExt):\w+\s*=\s*"[^"]*"|<((?:xmp|exif|exifEX|tiff|photoshop|aux|dc|xmpMM|Iptc4xmpCore|Iptc4xmpExt):\w+)\b[^>]*(?:/>|>.*?</\1>)""",
            RegexOption.DOT_MATCHES_ALL,
        )

        fun isHeic(b: ByteArray) = b.size > 12 && String(b, 4, 4, Charsets.ISO_8859_1) == "ftyp" && String(b, 8, 4, Charsets.ISO_8859_1) in setOf("heic", "heix", "mif1", "msf1", "heim", "heis")

        /** @throws SkippedException when the photo is better left alone than damaged. */
        fun read(b: ByteArray): HeicPhoto {
            if (!isHeic(b)) refuse("not a HEIC photo")
            val top = boxes(b, 0, b.size)
            // Several pictures in a row, or a video with pictures.
            if (top.any { it.type == "moov" }) refuse("sequence of pictures")
            val table = table(b, top.singleOrNull { it.type == "meta" } ?: refuse("no table"))
            checkNothingElse(b, top, table)
            return HeicPhoto(b, top, table)
        }

        /** Data that no item claims would be lost without a word. Zeroes are what an edit leaves behind. */
        private fun checkNothingElse(b: ByteArray, top: List<Box>, table: Table) {
            val pieces = table.places.values.filter { !it.inside }.flatMap { it.pieces }.sortedBy { it.first }
            var unknown = 0
            for (box in top.filter { it.type == "mdat" }) {
                var at = box.body
                for (piece in pieces.filter { it.first in box.body..<box.end } + listOf(box.end..box.end)) {
                    for (i in at until piece.first) if (b[i] != 0.toByte()) unknown++
                    at = maxOf(at, piece.last + 1)
                }
                if (at > box.end + 1) refuse("item across boxes")
            }
            if (pieces.any { p -> top.none { it.type == "mdat" && p.first >= it.body && p.last < it.end } }) refuse("item outside of the data")
            if (unknown > 64) refuse("$unknown unknown bytes")
        }

        private fun table(b: ByteArray, meta: Box): Table {
            val children = boxes(b, meta.body + 4, meta.end)
            fun child(type: String) = children.singleOrNull { it.type == type } ?: refuse("no $type")
            fun idSize(box: Box, from: Int) = if (b[box.body] < from) 2 else 4
            val main = child("pitm")
            val types = LinkedHashMap<Int, String>()
            child("iinf").let { list ->
                for (e in boxes(b, list.body + if (b[list.body].toInt() == 0) 6 else 8, list.end)) {
                    val size = when (b[e.body].toInt()) { 2 -> 2; 3 -> 4; else -> refuse("old table") }
                    val id = get(b, e.body + 4, size).toInt()
                    if (get(b, e.body + 4 + size, 2) != 0L) refuse("protected item")
                    if (types.put(id, String(b, e.body + 6 + size, 4, Charsets.ISO_8859_1)) != null) refuse("item described twice")
                }
            }
            val parts = HashMap<Int, List<Int>>()
            children.singleOrNull { it.type == "iref" }?.let { list ->
                val size = idSize(list, 1)
                for (r in boxes(b, list.body + 4, list.end)) if (r.type == "dimg") {
                    val count = get(b, r.body + size, 2).toInt()
                    parts[get(b, r.body, size).toInt()] = List(count) { get(b, r.body + size + 2 + it * size, size).toInt() }
                }
            }
            val shared = boxes(b, child("iprp").body, child("iprp").end)
            val properties = HashMap<Int, List<Int>>()
            for (links in shared.filter { it.type == "ipma" }) eachLink(b, links) { id, at, long ->
                properties[id] = properties[id].orEmpty() + if (long) get(b, at, 2).toInt() and 0x7FFF else u8(b, at) and 0x7F
            }
            val all = shared.singleOrNull { it.type == "ipco" } ?: refuse("no properties")
            val places = places(b, child("iloc"), children.singleOrNull { it.type == "idat" })
            if (places.keys.any { it !in types }) refuse("item without a type")
            return Table(meta, children, get(b, main.body + 4, idSize(main, 1)).toInt(), types, places, parts, boxes(b, all.body, all.end), properties)
        }

        private fun places(b: ByteArray, box: Box, idat: Box?): Map<Int, Place> {
            val version = b[box.body].toInt()
            if (version !in 0..2) refuse("unknown table")
            var p = box.body + 4
            fun next(size: Int): Long { if (p + size > box.end) refuse("broken table"); return get(b, p, size).also { p += size } }
            val sizes = next(2).toInt()
            val idSize = if (version < 2) 2 else 4
            val places = LinkedHashMap<Int, Place>()
            repeat(next(idSize).toInt()) {
                val id = next(idSize).toInt()
                val method = if (version == 0) 0 else next(2).toInt() and 15
                if (method > 1 || next(2) != 0L) refuse("item kept elsewhere")
                val base = next(sizes ushr 4 and 15)
                val from = if (method == 1) idat?.body ?: refuse("no idat") else 0
                val to = if (method == 1) idat!!.end else b.size
                val pieces = List(next(2).toInt()) {
                    if (version > 0) next(sizes and 15)
                    val start = from + base + next(sizes ushr 12)
                    val size = next(sizes ushr 8 and 15)
                    if (size <= 0 || start < from || start + size > to) refuse("broken table")
                    start.toInt()..<(start + size).toInt()
                }
                if (pieces.isEmpty() || places.put(id, Place(pieces, method == 1)) != null) refuse("broken table")
            }
            return places
        }

        /** Calls [action] with the item, the position and the length, two bytes or one, of each link to a property. */
        private inline fun eachLink(b: ByteArray, box: Box, action: (id: Int, at: Int, long: Boolean) -> Unit) {
            val idSize = if (b[box.body].toInt() == 0) 2 else 4
            val long = b[box.body + 3].toInt() and 1 != 0
            var p = box.body + 8
            for (n in 0 until get(b, box.body + 4, 4)) {
                if (p + idSize + 1 > box.end) refuse("broken table")
                val id = get(b, p, idSize).toInt()
                val count = u8(b, p + idSize)
                p += idSize + 1
                if (p + count * (if (long) 2 else 1) > box.end) refuse("broken table")
                for (k in 0 until count) { action(id, p, long); p += if (long) 2 else 1 }
            }
        }

        private fun boxes(b: ByteArray, from: Int, to: Int): List<Box> {
            val boxes = ArrayList<Box>()
            var at = from
            while (at < to) {
                if (at + 8 > to) refuse("unknown data")
                val short = get(b, at, 4)
                val head = if (short == 1L) 16 else 8
                if (at + head > to) refuse("broken box")
                // 0 means "until the end of the file".
                val size = when (short) { 0L -> if (to == b.size) (to - at).toLong() else 0; 1L -> get(b, at + 8, 8); else -> short }
                if (size < head || size > to - at) refuse("broken box")
                boxes += Box(String(b, at + 4, 4, Charsets.ISO_8859_1), at, at + head, at + size.toInt())
                at += size.toInt()
            }
            return boxes
        }

        private fun box(type: String, content: ByteArray) = int(8 + content.size) + type.toByteArray() + content
        private fun int(v: Int) = ByteArray(4) { (v ushr (24 - 8 * it)).toByte() }
        private fun short(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())
        private fun u8(b: ByteArray, at: Int) = b[at].toInt() and 0xFF
        private fun get(b: ByteArray, at: Int, size: Int): Long {
            if (at < 0 || at + size > b.size) refuse("broken file")
            return (0 until size).fold(0L) { v, k -> v shl 8 or (b[at + k].toLong() and 0xFF) }
        }

        private fun refuse(why: String): Nothing = throw SkippedException(SkipReason.UnsupportedFormat, "HEIC: $why")
    }
}
