package fr.bajou.core.details

import fr.bajou.core.JpegContainer
import fr.bajou.core.UnsupportedJpegException
import java.util.zip.CRC32

/** One photo format: where its Exif data is, and how to put it back. */
internal interface PhotoFormat {
    fun exif(photo: ByteArray): ByteArray?

    /** The photo with other Exif data, and with what the XMP text says of it erased. */
    fun edit(photo: ByteArray, exif: ByteArray, change: DetailsChange): ByteArray

    /** What an edit must leave as it was, besides the Exif data. */
    fun untouched(photo: ByteArray): List<Any>
}

internal fun photoFormat(head: ByteArray): PhotoFormat = when {
    head.startsWith(0xFF, 0xD8) -> Jpeg
    head.startsWith(0x89, 'P'.code, 'N'.code, 'G'.code) -> Png
    head.size >= 12 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> Heif
    else -> unsupported("unknown photo format")
}

private fun ByteArray.startsWith(vararg bytes: Int) = size >= bytes.size && bytes.indices.all { this[it] == bytes[it].toByte() }

/** Blanks the dates and places repeated in the XMP text. Same length, so nothing moves. */
internal fun blankXmp(text: String, change: DetailsChange): String {
    val names = buildList {
        if (change.place != Change.Keep) { add("exif:GPS\\w+"); add("photoshop:(?:City|State|Country)"); add("Iptc4xmpCore:Location") }
        if (change.date != Change.Keep) { add("exif:DateTime(?:Original|Digitized)"); add("xmp:CreateDate"); add("photoshop:DateCreated") }
    }
    if (names.isEmpty()) return text
    val name = names.joinToString("|", "(?:", ")")
    return text.replace(Regex("""\b($name)\s*=\s*("[^"]*"|'[^']*')|<($name)\b[^>]*(?:/>|>.*?</\3>)""", RegexOption.DOT_MATCHES_ALL)) { " ".repeat(it.value.length) }
}

private fun blankXmp(b: ByteArray, from: Int, to: Int, change: DetailsChange) =
    blankXmp(String(b, from, to - from, Charsets.ISO_8859_1), change).toByteArray(Charsets.ISO_8859_1).copyInto(b, from)

/** Erases what the short video of a motion photo says, when it ends the file. */
private fun eraseMotion(photo: ByteArray, from: Int, change: DetailsChange) {
    if (from >= photo.size) return
    Mp4Details.erase(photo.copyOfRange(from, photo.size), change.date != Change.Keep, change.place != Change.Keep).copyInto(photo, from)
}

internal object Jpeg : PhotoFormat {
    private fun <T> guarded(action: () -> T): T = try { action() } catch (e: UnsupportedJpegException) { unsupported(e.message.orEmpty()) }

    override fun exif(photo: ByteArray) = guarded { JpegContainer.exif(photo) }

    override fun edit(photo: ByteArray, exif: ByteArray, change: DetailsChange) = guarded {
        val out = JpegContainer.withExif(photo, exif)
        for (s in xmp(out)) blankXmp(out, s.start + 4 + JpegContainer.XMP_ID.length, s.end, change)
        eraseMotion(out, out.size - JpegContainer.extras(out).motionVideoBytes.toInt(), change)
        out
    }

    override fun untouched(photo: ByteArray) = guarded {
        val p = JpegContainer.parse(photo)
        val extras = JpegContainer.extras(photo)
        val video = extras.motionVideoBytes.toInt()
        val pictures = JpegContainer.indexedPictures(photo)
        val apps = p.segments.filter { s -> s.marker != 0xE1 && s.marker != 0xE2 }.map { photo.copyOfRange(it.start, it.end).toList() }
        val profiles = p.segments.count { it.marker == 0xE2 }
        listOf(p.width, p.height, apps, profiles, video, extras.hasGainMap, photo.copyOfRange(p.scanStart, photo.size - video).contentHashCode()) +
            pictures.map { it - p.end } + pictures.map { it + 1 < photo.size && photo[it] == 0xFF.toByte() && photo[it + 1] == 0xD8.toByte() }
    }

    private fun xmp(b: ByteArray) = JpegContainer.parse(b).segments.filter { s ->
        s.marker == 0xE1 && String(b, s.start + 4, minOf(JpegContainer.XMP_ID.length, s.end - s.start - 4), Charsets.ISO_8859_1) == JpegContainer.XMP_ID
    }
}

internal object Png : PhotoFormat {
    private class Chunk(val type: String, val start: Int, val size: Int) { val end get() = start + 12 + size }

    override fun exif(photo: ByteArray) = chunks(photo).firstOrNull { it.type == "eXIf" }?.let { photo.copyOfRange(it.start + 8, it.start + 8 + it.size) }

    override fun edit(photo: ByteArray, exif: ByteArray, change: DetailsChange): ByteArray {
        val chunks = chunks(photo)
        if (chunks.any { it.type.endsWith("Xt") && String(photo, it.start + 8, minOf(17, it.size), Charsets.ISO_8859_1) == "XML:com.adobe.xmp" }) {
            unsupported("PNG with XMP data")
        }
        val old = chunks.firstOrNull { it.type == "eXIf" }
        val at = old?.start ?: chunks.first { it.type == "IDAT" }.start
        val content = "eXIf".toByteArray() + exif
        return photo.copyOfRange(0, at) + int(exif.size) + content + int(CRC32().apply { update(content) }.value.toInt()) + photo.copyOfRange(old?.end ?: at, photo.size)
    }

    override fun untouched(photo: ByteArray): List<Any> =
        chunks(photo).filter { it.type != "eXIf" }.map { it.type to photo.copyOfRange(it.start, it.end).contentHashCode() }

    private fun chunks(b: ByteArray): List<Chunk> {
        val chunks = ArrayList<Chunk>()
        var at = 8
        while (chunks.lastOrNull()?.type != "IEND") {
            if (at + 12 > b.size) unsupported("broken PNG")
            val size = (0..3).fold(0) { v, k -> (v shl 8) or (b[at + k].toInt() and 0xFF) }
            if (size < 0 || size > b.size - at - 12) unsupported("broken PNG")
            chunks += Chunk(String(b, at + 4, 4, Charsets.ISO_8859_1), at, size)
            at += 12 + size
        }
        if (at != b.size || chunks.none { it.type == "IDAT" }) unsupported("unusual PNG")
        return chunks
    }

    private fun int(v: Int) = ByteArray(4) { (v ushr (24 - 8 * it)).toByte() }
}

/** HEIC and AVIF photos. The Exif data is a block found through a table, so the picture never moves. */
internal object Heif : PhotoFormat {
    private class Box(val type: String, val start: Int, val body: Int, val end: Int)

    /** [lengthAt] and [offsetAt] are where the table keeps these values, each on 4 bytes. */
    private class Item(val id: Int, val start: Int, val size: Int, val offsetAt: Int, val lengthAt: Int, val base: Long)

    override fun exif(photo: ByteArray): ByteArray? = item(photo, "Exif")?.let { photo.copyOfRange(tiffStart(photo, it), it.start + it.size) }

    override fun edit(photo: ByteArray, exif: ByteArray, change: DetailsChange): ByteArray {
        val item = item(photo, "Exif") ?: unsupported("HEIC without Exif data")
        val head = photo.copyOfRange(item.start, tiffStart(photo, item))
        val content = head + exif
        val top = boxes(photo, 0, photo.size)
        val motion = top.firstOrNull { it.type == "mpvd" }
        val out: ByteArray
        if (content.size == item.size) {
            out = photo.copyOf()
            content.copyInto(out, item.start)
        } else {
            // The video of a motion photo is found from the end of the file: nothing may be added after it.
            if (motion != null || top.last().type !in setOf("mdat", "free", "meta")) unsupported("no room in this HEIC")
            val at = photo.size + 8
            out = photo + int(content.size + 8) + "mdat".toByteArray() + content
            out.fill(0, item.start, item.start + item.size)
            int((at - item.base).toInt()).copyInto(out, item.offsetAt)
            int(content.size).copyInto(out, item.lengthAt)
        }
        item(out, "mime")?.let { blankXmp(out, it.start, it.start + it.size, change) }
        motion?.let { if (it.end == out.size) eraseMotion(out, it.body, change) else unsupported("unusual motion photo") }
        return out
    }

    override fun untouched(photo: ByteArray): List<Any> {
        val exif = item(photo, "Exif")?.id
        return items(photo).filterKeys { it != exif }.map { (id, item) -> Triple(id, item.start, item.size) } +
            types(photo).filterValues { it != "Exif" && it != "mime" }.keys.mapNotNull { id ->
                items(photo)[id]?.let { photo.copyOfRange(it.start, it.start + it.size).contentHashCode() }
            } + listOf(properties(photo))
    }

    /** Size, rotation and colors of the pictures. */
    private fun properties(b: ByteArray) = meta(b).firstOrNull { it.type == "iprp" }?.let { b.copyOfRange(it.start, it.end).contentHashCode() } ?: 0

    /** The block starts with the number of bytes to skip before the Exif data itself. */
    private fun tiffStart(b: ByteArray, item: Item): Int {
        val start = item.start + 4L + get(b, item.start, 4)
        if (item.size < 12 || start > item.start + item.size - 8) unsupported("broken HEIC")
        return start.toInt()
    }

    private fun item(b: ByteArray, type: String): Item? {
        val ids = types(b).filterValues { it == type }.keys
        if (ids.size > 1) unsupported("several $type blocks")
        val id = ids.firstOrNull() ?: return null
        return items(b)[id] ?: unsupported("unusual HEIC")
    }

    private fun meta(b: ByteArray): List<Box> {
        val meta = boxes(b, 0, b.size).firstOrNull { it.type == "meta" } ?: unsupported("HEIC without an index")
        return boxes(b, meta.body + 4, meta.end)
    }

    private fun types(b: ByteArray): Map<Int, String> {
        val table = meta(b).firstOrNull { it.type == "iinf" } ?: unsupported("HEIC without an index")
        val from = table.body + if (b[table.body].toInt() == 0) 6 else 8
        return boxes(b, from, table.end).filter { it.type == "infe" }.associate { e ->
            when (b[e.body].toInt()) {
                2 -> get(b, e.body + 4, 2).toInt() to String(b, e.body + 8, 4, Charsets.ISO_8859_1)
                3 -> get(b, e.body + 4, 4).toInt() to String(b, e.body + 10, 4, Charsets.ISO_8859_1)
                else -> unsupported("old HEIC")
            }
        }
    }

    /** Blocks stored in one piece in the file. Others are left out, and an edit that needs one of them is refused. */
    private fun items(b: ByteArray): Map<Int, Item> {
        val table = meta(b).firstOrNull { it.type == "iloc" } ?: unsupported("HEIC without an index")
        val version = b[table.body].toInt()
        if (version !in 0..2) unsupported("unknown HEIC index")
        var p = table.body + 4
        fun next(size: Int): Long { if (p + size > table.end) unsupported("broken HEIC"); return get(b, p, size).also { p += size } }
        val sizes = next(2).toInt()
        val offsetSize = sizes ushr 12
        val lengthSize = sizes ushr 8 and 15
        val baseSize = sizes ushr 4 and 15
        val indexSize = if (version == 0) 0 else sizes and 15
        val found = LinkedHashMap<Int, Item>()
        repeat(next(if (version < 2) 2 else 4).toInt()) {
            val id = next(if (version < 2) 2 else 4).toInt()
            val method = if (version == 0) 0 else next(2).toInt() and 15
            next(2)
            val base = next(baseSize)
            val pieces = next(2).toInt()
            repeat(pieces) {
                next(indexSize)
                val offsetAt = p
                val start = base + next(offsetSize)
                val lengthAt = p
                val size = next(lengthSize)
                if (pieces == 1 && method == 0 && offsetSize == 4 && lengthSize == 4) {
                    if (size <= 0 || start + size > b.size) unsupported("broken HEIC")
                    found[id] = Item(id, start.toInt(), size.toInt(), offsetAt, lengthAt, base)
                }
            }
        }
        return found
    }

    private fun boxes(b: ByteArray, from: Int, to: Int): List<Box> {
        val boxes = ArrayList<Box>()
        var at = from
        while (at < to) {
            if (at + 8 > to) unsupported("unknown data in the HEIC")
            val short = get(b, at, 4)
            val isLong = short == 1L && at + 16 <= to
            val size = when { isLong -> get(b, at + 8, 8); short == 0L && to == b.size -> (to - at).toLong(); else -> short }
            if (size < 8 || size > to - at) unsupported("broken HEIC")
            // A last box "until the end of the file" cannot be followed by another one.
            val type = if (short == 0L) "open" else String(b, at + 4, 4, Charsets.ISO_8859_1)
            boxes += Box(type, at, at + if (isLong) 16 else 8, (at + size).toInt())
            at += size.toInt()
        }
        return boxes
    }

    private fun get(b: ByteArray, at: Int, size: Int): Long = (0 until size).fold(0L) { v, k -> (v shl 8) or (b[at + k].toLong() and 0xFF) }
    private fun int(v: Int) = ByteArray(4) { (v ushr (24 - 8 * it)).toByte() }
}
