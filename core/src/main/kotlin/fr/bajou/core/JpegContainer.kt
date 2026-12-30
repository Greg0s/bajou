package fr.bajou.core

/** A JPEG better left alone than damaged. */
class UnsupportedJpegException(message: String) : Exception(message)

/**
 * Replaces only the main picture of a JPEG.
 *
 * Everything else is copied byte for byte from the original: Exif, XMP, color profile, and what sits after
 * the main picture, the gain map (Ultra HDR) and the video of motion photos.
 * What the person asks to remove is blanked in place, so that no offset inside the file moves.
 */
object JpegContainer {

    class Segment(val marker: Int, val start: Int, val end: Int) {
        val isApp get() = marker in 0xE0..0xEF
    }

    class Parsed(
        val segments: List<Segment>,
        val scanStart: Int,
        /** End of the main picture, EOI marker included. */
        val end: Int,
        val width: Int,
        val height: Int,
    )

    fun parse(b: ByteArray): Parsed {
        if (b.size < 4 || u8(b, 0) != 0xFF || u8(b, 1) != 0xD8) unsupported("not a JPEG")
        val segments = ArrayList<Segment>()
        var width = 0
        var height = 0
        var scanStart = -1
        var p = 2
        while (true) {
            if (p + 1 >= b.size || u8(b, p) != 0xFF) unsupported("unexpected structure")
            val marker = u8(b, p + 1)
            when {
                marker == 0xFF -> { p++; continue }
                marker == 0xD9 -> {
                    if (scanStart < 0 || width == 0 || height == 0) unsupported("no picture")
                    return Parsed(segments, scanStart, p + 2, width, height)
                }
            }
            if (p + 3 >= b.size) unsupported("truncated file")
            val end = p + 2 + u16(b, p + 2)
            if (end > b.size || end < p + 4) unsupported("truncated file")
            if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                height = u16(b, p + 5)
                width = u16(b, p + 7)
            }
            if (marker == 0xDA) {
                if (scanStart < 0) scanStart = p
                p = skipEntropyData(b, end)
            } else {
                if (scanStart < 0) segments += Segment(marker, p, end)
                p = end
            }
        }
    }

    private fun skipEntropyData(b: ByteArray, from: Int): Int {
        var p = from
        while (p + 1 < b.size) {
            if (b[p] == 0xFF.toByte()) {
                val m = u8(b, p + 1)
                if (m != 0 && m != 0xFF && m !in 0xD0..0xD7) return p
            }
            p++
        }
        unsupported("truncated file")
    }

    /** APP14 (Adobe) describes the color coding of the former picture. */
    private fun kept(p: Parsed) = p.segments.filter { (it.isApp && it.marker != 0xEE) || it.marker == 0xFE }

    /** What [replacePrimary] keeps from [original]: metadata, color profile, thumbnail, gain map, motion video. */
    fun bytesBesidesPicture(original: ByteArray): Int = parse(original).let { p -> kept(p).sumOf { it.end - it.start } + original.size - p.end }

    /** [encoded] gives the pixels, [original] everything else. Another size is refused unless [resized]. */
    fun replacePrimary(original: ByteArray, encoded: ByteArray, resized: Boolean = false): ByteArray {
        val o = parse(original)
        val e = parse(encoded)
        if (!resized && (o.width != e.width || o.height != e.height)) unsupported("different dimensions")

        val head = kept(o)
        val tables = e.segments.filter { !it.isApp && it.marker != 0xFE }
        val tail = original.size - o.end
        val primarySize = 2 + head.sumOf { it.end - it.start } + tables.sumOf { it.end - it.start } +
            (e.end - e.scanStart)
        val out = ByteArray(primarySize + tail)
        out[0] = 0xFF.toByte()
        out[1] = 0xD8.toByte()
        var p = 2
        fun copy(src: ByteArray, start: Int, end: Int) {
            src.copyInto(out, p, start, end)
            p += end - start
        }
        for (s in head) {
            val at = p
            copy(original, s.start, s.end)
            if (isMpf(original, s)) patchMpf(out, at, s.end - s.start, s.start, o.end, primarySize)
        }
        for (s in tables) copy(encoded, s.start, s.end)
        copy(encoded, e.scanStart, e.end)
        check(p == primarySize)
        copy(original, o.end, original.size)
        return out
    }

    /** The Exif data of the photo, without its header, or null if there is none. */
    fun exif(b: ByteArray): ByteArray? =
        parse(b).segments.firstOrNull { isExif(b, it) }?.let { b.copyOfRange(it.start + 4 + EXIF_ID.length, it.end) }

    /** Same as [exif], from the first bytes of a file only. Null as well when the Exif data comes after them. */
    fun exifInHead(b: ByteArray): ByteArray? {
        var p = 2
        while (p + 4 <= b.size && u8(b, p) == 0xFF && u8(b, p + 1) != 0xDA) {
            val end = p + 2 + u16(b, p + 2)
            if (end > b.size) return null
            if (isExif(b, Segment(u8(b, p + 1), p, end))) return b.copyOfRange(p + 4 + EXIF_ID.length, end)
            p = end
        }
        return null
    }

    /** Replaces the Exif data, or adds it. Every other byte is kept, and the index of the pictures that follow is adjusted. */
    fun withExif(original: ByteArray, exif: ByteArray): ByteArray {
        val o = parse(original)
        val length = 2 + EXIF_ID.length + exif.size
        if (length > 0xFFFF) unsupported("no room left for the Exif data")
        val old = o.segments.firstOrNull { isExif(original, it) }
        // The Exif data comes first, or right after the JFIF header.
        val from = old?.start ?: o.segments.firstOrNull()?.takeIf { it.marker == 0xE0 }?.end ?: 2
        val to = old?.end ?: from
        val shift = 2 + length - (to - from)
        val out = ByteArray(original.size + shift)
        original.copyInto(out, 0, 0, from)
        byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length ushr 8).toByte(), length.toByte()).copyInto(out, from)
        EXIF_ID.toByteArray(Charsets.ISO_8859_1).copyInto(out, from + 4)
        exif.copyInto(out, from + 4 + EXIF_ID.length)
        original.copyInto(out, to + shift, to)
        for (s in o.segments) if (isMpf(original, s)) {
            patchMpf(out, if (s.start >= to) s.start + shift else s.start, s.end - s.start, s.start, o.end, o.end + shift)
        }
        return out
    }

    /** The positions of the pictures that the index announces after the main one. */
    fun indexedPictures(b: ByteArray): List<Int> {
        val found = ArrayList<Int>()
        for (s in parse(b).segments) if (isMpf(b, s)) eachMpfEntry(b, s.start, s.end - s.start) { entry, get32, _ ->
            if (get32(entry + 8) != 0) found += s.start + 8 + get32(entry + 8)
        }
        return found
    }

    /** Checks that nothing but the main picture changed. Returns the first difference. */
    fun findDifference(original: ByteArray, result: ByteArray): String? {
        val o = parse(original)
        val r = parse(result)
        fun keep(b: ByteArray, p: Parsed) = p.segments
            .filter { it.isApp && it.marker != 0xEE && !isMpf(b, it) }
            .map { b.copyOfRange(it.start, it.end) }
        val a = keep(original, o)
        val c = keep(result, r)
        if (a.size != c.size || a.indices.any { !a[it].contentEquals(c[it]) }) return "metadata"
        if (original.size - o.end != result.size - r.end) return "extra data"
        for (i in 0 until original.size - o.end) {
            if (original[o.end + i] != result[r.end + i]) return "extra data"
        }
        return null
    }

    private fun isMpf(b: ByteArray, s: Segment) =
        s.marker == 0xE2 && s.end - s.start > 16 && matches(b, s.start + 4, "MPF\u0000")

    /**
     * The MPF index gives the position of the next pictures, counted from its own header:
     * it must follow when the main picture changes weight.
     */
    private fun patchMpf(out: ByteArray, at: Int, size: Int, oldAt: Int, oldEnd: Int, newEnd: Int, growth: Int = newEnd - oldEnd) {
        val shift = (newEnd - at) - (oldEnd - oldAt)
        var isFirst = true
        eachMpfEntry(out, at, size) { entry, get32, put32 ->
            if (isFirst) put32(entry + 4, get32(entry + 4) + growth)
            else if (get32(entry + 8) != 0) put32(entry + 8, get32(entry + 8) + shift)
            isFirst = false
        }
    }

    private fun eachMpfEntry(b: ByteArray, at: Int, size: Int, action: (entry: Int, get32: (Int) -> Int, put32: (Int, Int) -> Unit) -> Unit) {
        val h = at + 8
        val limit = at + size
        val little = when {
            matches(b, h, "II") -> true
            matches(b, h, "MM") -> false
            else -> unsupported("unreadable MPF index")
        }
        fun get16(i: Int) = if (little) u8(b, i) or (u8(b, i + 1) shl 8) else u16(b, i)
        fun get32(i: Int) = if (little) get16(i) or (get16(i + 2) shl 16) else (get16(i) shl 16) or get16(i + 2)
        fun put32(i: Int, v: Int) {
            for (k in 0..3) b[i + k] = (v ushr (if (little) 8 * k else 24 - 8 * k)).toByte()
        }
        fun need(ok: Boolean) { if (!ok) unsupported("unreadable MPF index") }
        val ifd = h + get32(h + 4)
        need(ifd in h until limit - 2)
        for (n in 0 until get16(ifd)) {
            val f = ifd + 2 + 12 * n
            need(f + 12 <= limit)
            if (get16(f) != 0xB002) continue
            val bytes = get32(f + 4)
            val entries = h + get32(f + 8)
            need(bytes % 16 == 0 && entries >= h && entries + bytes <= limit)
            for (i in 0 until bytes / 16) action(entries + 16 * i, ::get32, ::put32)
        }
    }

    class Extras(val hasGainMap: Boolean, val motionVideoBytes: Long, val primaryBytes: Long)

    /** Finds the gain map and the embedded video, from the XMP. */
    fun extras(b: ByteArray): Extras {
        val p = parse(b)
        val xmp = p.segments
            .filter { it.marker == 0xE1 && matches(b, it.start + 4, XMP_ID) }
            .joinToString("") { String(b, it.start + 4 + XMP_ID.length, it.end - it.start - 4 - XMP_ID.length, Charsets.UTF_8) }
        val tail = (b.size - p.end).toLong()
        val items = Regex("<Container:Item\\b[^>]*>").findAll(xmp).map { it.value }
        val motion = items.firstOrNull { it.contains("Semantic=\"MotionPhoto\"") }
            ?.let { Regex("Length=\"(\\d+)\"").find(it) }
            ?: Regex("MicroVideoOffset=\"(\\d+)\"").find(xmp)
        val video = motion?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it in 1..tail } ?: 0
        return Extras(items.any { it.contains("Semantic=\"GainMap\"") } && tail > 0, video, p.end.toLong())
    }

    /**
     * Removes the video of a motion photo. Its mention in the XMP is blanked, so that the picture
     * stays an ordinary HDR photo.
     */
    fun removeMotion(b: ByteArray): ByteArray {
        val video = extras(b).motionVideoBytes.toInt()
        if (video == 0) return b
        val out = b.copyOf(b.size - video)
        editXmp(out) { text ->
            text.replace(containerItem("MotionPhoto"), ::blank)
                .replace(Regex("\\b\\w+:(MotionPhoto|MicroVideo)(Version|Offset|PresentationTimestampUs)?=\"[^\"]*\""), ::blank)
        }
        if (extras(out).motionVideoBytes != 0L) unsupported("motion video cannot be removed cleanly")
        return out
    }

    /** Removes the gain map: the photo becomes an ordinary one. A motion video stays. */
    fun removeHdr(b: ByteArray): ByteArray {
        val extras = extras(b)
        if (!extras.hasGainMap) return b
        val p = parse(b)
        val video = extras.motionVideoBytes.toInt()
        val dropped = p.segments.filter { isMpf(b, it) || isGainMapInfo(b, it) }
        val out = java.io.ByteArrayOutputStream(b.size)
        var at = 0
        for (s in dropped) { out.write(b, at, s.start - at); at = s.end }
        out.write(b, at, p.end - at)
        out.write(b, b.size - video, video)
        val result = out.toByteArray()
        editXmp(result) { it.replace(containerItem("GainMap"), ::blank).replace(Regex("\\bhdrgm:\\w+=\"[^\"]*\""), ::blank) }
        val left = extras(result)
        if (left.hasGainMap || left.motionVideoBytes != extras.motionVideoBytes) unsupported("gain map cannot be removed cleanly")
        return result
    }

    /** Removes where the photo was taken, everywhere it is written. */
    fun removePlace(b: ByteArray): ByteArray {
        val out = b.copyOf()
        checkExtraPictures(b)
        for (s in parse(b).segments) if (isExif(b, s)) ExifBytes(out, s.start + 10, s.end).removePlace()
        editXmp(out) { blankProperties(it, "exif:GPS\\w*") }
        val video = extras(b).motionVideoBytes.toInt()
        // MP4 players skip a "free" box, whatever it contains.
        val from = out.size - video
        for (i in from + 4 until out.size - 4) {
            val place = matches(out, i, "\u00A9xyz") || matches(out, i, "loci")
            if (place && u8(out, i - 4) == 0 && u8(out, i - 3) == 0 && u16(out, i - 2) in 8..1024) "free".toByteArray().copyInto(out, i)
            if (matches(out, i, "location.ISO6709")) unsupported("place inside the motion video")
        }
        return out
    }

    /** Keeps the orientation and what HDR needs, nothing else. The motion video goes too: it carries its own date. */
    fun removeMetadata(b: ByteArray): ByteArray {
        val still = removeMotion(b)
        checkExtraPictures(still)
        val p = parse(still)
        val keepXmp = extras(still).hasGainMap
        val orientation = p.segments.firstOrNull { isExif(still, it) }?.let { ExifBytes(still, it.start + 10, it.end).orientation() } ?: 1
        val out = java.io.ByteArrayOutputStream(still.size)
        out.write(still, 0, 2)
        out.write(ExifBytes.onlyOrientation(orientation))
        val kept = p.segments.filter { s ->
            when (s.marker) {
                0xE1 -> keepXmp && matches(still, s.start + 4, XMP_ID)
                0xED, 0xFE -> false
                else -> true
            }
        }
        for (s in kept) out.write(still, s.start, s.end - s.start)
        out.write(still, p.scanStart, still.size - p.scanStart)
        val result = out.toByteArray()
        editXmp(result) { blankProperties(it, "(?:xmp|exif|exifEX|tiff|photoshop|aux|dc|xmpMM|xmpNote|Iptc4xmpCore|Iptc4xmpExt|GPano):\\w+") }
        // Every segment before MPF moved by the same amount as MPF itself: its offsets still hold.
        // The first entry is the size of the main picture, which did change.
        val r = parse(result)
        for (s in r.segments) if (isMpf(result, s)) patchMpf(result, s.start, s.end - s.start, s.start, r.end, r.end, r.end - p.end)
        val text = r.segments.filter { it.marker == 0xE1 }.joinToString("") { String(result, it.start, it.end - it.start, Charsets.ISO_8859_1) }
        if (Regex("\\d{4}-\\d\\d-\\d\\dT|GPS").containsMatchIn(text)) unsupported("metadata cannot be removed cleanly")
        return result
    }

    /** Writes the new size where the Exif repeats it. */
    fun updateExifSize(b: ByteArray, width: Int, height: Int): ByteArray {
        val out = b.copyOf()
        for (s in parse(b).segments) if (isExif(b, s)) ExifBytes(out, s.start + 10, s.end).setSize(width, height)
        return out
    }

    /** A second picture with its own Exif could still tell the date or the place. */
    private fun checkExtraPictures(b: ByteArray) {
        val end = b.size - extras(b).motionVideoBytes.toInt()
        for (i in parse(b).end until end - 6) if (matches(b, i, "Exif\u0000\u0000")) unsupported("metadata inside a second picture")
    }

    private fun blank(m: MatchResult) = " ".repeat(m.value.length)

    private fun containerItem(semantic: String) = Regex(
        "<rdf:li\\b[^>]*>\\s*<Container:Item\\b[^>]*Semantic=\"$semantic\"[^>]*(/>|>\\s*</Container:Item>)\\s*</rdf:li>",
    )

    private fun blankProperties(xmp: String, name: String) = xmp
        .replace(Regex("\\b$name=\"[^\"]*\""), ::blank)
        .replace(Regex("<($name)\\b[^>]*(?:/>|>.*?</\\1>)", RegexOption.DOT_MATCHES_ALL), ::blank)

    /** Edits the XMP without moving a byte around it. */
    private fun editXmp(b: ByteArray, edit: (String) -> String) {
        for (s in parse(b).segments) {
            if (s.marker != 0xE1 || !matches(b, s.start + 4, XMP_ID)) continue
            val from = s.start + 4 + XMP_ID.length
            val text = edit(String(b, from, s.end - from, Charsets.ISO_8859_1)).toByteArray(Charsets.ISO_8859_1)
            check(text.size == s.end - from)
            text.copyInto(b, from)
        }
    }

    private fun isExif(b: ByteArray, s: Segment) = s.marker == 0xE1 && s.end - s.start > 18 && matches(b, s.start + 4, EXIF_ID)
    private fun isGainMapInfo(b: ByteArray, s: Segment) = s.marker == 0xE2 && matches(b, s.start + 4, "urn:iso:std:iso:ts:21496")

    private const val EXIF_ID = "Exif\u0000\u0000"
    internal const val XMP_ID = "http://ns.adobe.com/xap/1.0/\u0000"

    private fun matches(b: ByteArray, at: Int, s: String) =
        at + s.length <= b.size && s.indices.all { u8(b, at + it) == s[it].code }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun u16(b: ByteArray, i: Int) = (u8(b, i) shl 8) or u8(b, i + 1)
    private fun unsupported(why: String): Nothing = throw UnsupportedJpegException(why)
}
