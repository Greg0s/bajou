package fr.bajou.core.details

import fr.bajou.core.map.GeoPoint
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Edits the date and place of an MP4 or MOV video without touching its images and sound.
 *
 * Only the index of the video (the `moov` box) changes. When it grows and has no room, the new one goes at the end of
 * the file and the former one becomes an empty box, so that a video of several gigabytes needs a few kilobytes of writing.
 */
internal object Mp4Details {
    private class Box(val type: String, val start: Long, val size: Long)

    fun read(source: ByteSource): Details {
        val moov = moov(source, topLevel(source))
        val time = children(moov, HEADER).firstOrNull { it.type == "mvhd" }?.let { time(moov, it.start.toInt()) } ?: 0
        val date = if (time <= 0) null else Instant.ofEpochSecond(time - EPOCH_1904)
        return Details(date?.let { DateTaken(it.atOffset(ZoneOffset.UTC).toLocalDateTime(), it) }, place(moov))
    }

    fun contents(source: ByteSource): VideoContents {
        val moov = moov(source, topLevel(source))
        val top = children(moov, HEADER)
        val kinds = top.filter { it.type == "trak" }.map { track ->
            fun inside(box: Box, type: String) = children(moov, box.start.toInt() + HEADER, box.end).firstOrNull { it.type == type }
            inside(track, "mdia")?.let { inside(it, "hdlr") }?.takeIf { it.size >= 20 }?.let { type(moov, it.start.toInt() + 16) }
        }
        val labels = ArrayList<VideoLabel>()
        for (box in top + top.filter { it.type == "udta" }.flatMap { children(moov, it.start.toInt() + HEADER, it.end) }) if (box.type == "meta") {
            val meta = moov.copyOfRange(box.start.toInt(), box.end)
            val names = appleNames(meta) ?: continue
            val list = children(meta, listStart(meta)).firstOrNull { it.type == "ilst" } ?: continue
            for (item in children(meta, list.start.toInt() + HEADER, list.end)) {
                val name = names.getOrNull(get32(meta, item.start.toInt() + 4).toInt() - 1) ?: continue
                val data = children(meta, item.start.toInt() + HEADER, item.end).firstOrNull { it.type == "data" && it.size >= 16 } ?: continue
                val at = data.start.toInt()
                labels += VideoLabel(name, get32(meta, at + 8).toInt(), meta.copyOfRange(at + 16, data.end))
            }
        }
        return VideoContents(labels, kinds.count { it == "vide" }, kinds.count { it == "soun" })
    }

    fun edit(source: ByteSource, change: DetailsChange): FileEdit {
        val boxes = topLevel(source)
        val at = boxes.indexOfFirst { it.type == "moov" }
        val old = moov(source, boxes)
        val new = rewriteMoov(old, change)
        val start = boxes[at].start
        if (new.contentEquals(old)) return FileEdit(emptyList(), source.size)

        // Empty boxes right after the index are room to grow.
        val spare = boxes.drop(at + 1).takeWhile { it.type == "free" || it.type == "skip" }
        val room = old.size + spare.sumOf { it.size }
        val left = room - new.size
        val isLast = at + 1 + spare.size == boxes.size
        return when {
            left == 0L -> FileEdit(listOf(FileEdit.Write(start, new)), source.size)
            left >= HEADER && left <= Int.MAX_VALUE -> {
                // Only what the former index covered needs erasing: spare room is already empty.
                val erased = ByteArray(maxOf(HEADER, old.size - new.size))
                write32(erased, 0, left.toInt())
                "free".toByteArray().copyInto(erased, 4)
                FileEdit(listOf(FileEdit.Write(start, new + erased)), source.size)
            }
            isLast -> FileEdit(listOf(FileEdit.Write(start, new)), start + new.size)
            else -> {
                val erased = ByteArray(old.size)
                old.copyInto(erased, 0, 0, 4)
                "free".toByteArray().copyInto(erased, 4)
                FileEdit(listOf(FileEdit.Write(start, erased), FileEdit.Write(source.size, new)), source.size + new.size)
            }
        }
    }

    /**
     * Erases the place, and the date if asked, of the short video inside a motion photo. The size does not change.
     * The photo itself carries the new values.
     */
    fun erase(video: ByteArray, date: Boolean, place: Boolean): ByteArray {
        val out = video.copyOf()
        val source = ArraySource(video)
        val box = topLevel(source).first { it.type == "moov" }
        val moov = moov(source, listOf(box))
        val details = read(source)
        if (place && details.place != null) {
            val udta = children(moov, HEADER).firstOrNull { it.type == "udta" } ?: unsupported("place written in an unknown way")
            for (item in children(moov, udta.start.toInt() + HEADER, udta.end)) if (item.type in PLACES) {
                "free".toByteArray().copyInto(moov, item.start.toInt() + 4)
                moov.fill(0, item.start.toInt() + HEADER, item.end)
            }
        }
        if (date) setTimes(moov, 0)
        moov.copyInto(out, box.start.toInt())
        if (place && place(moov) != null) unsupported("place written in an unknown way")
        return out
    }

    /** What an edit must not change: where the images and sound are, and the tables that locate them. */
    fun untouched(source: ByteSource): List<Any> {
        val boxes = topLevel(source)
        val moov = moov(source, boxes)
        fun walk(from: Int, to: Int): List<Any> = children(moov, from, to).flatMap { box ->
            val start = box.start.toInt()
            when (box.type) {
                "trak", "mdia" -> walk(start + HEADER, box.end)
                "tkhd", "mdhd", "mvhd" -> listOf(box.type, withoutTimes(moov.copyOfRange(start, box.end)))
                "udta" -> children(moov, start + HEADER, box.end).filter { it.type !in PLACES && it.type != "free" && it.type != "meta" }
                    .map { moov.copyOfRange(it.start.toInt(), it.end).toList() }
                "meta" -> listOf("meta")
                "free" -> emptyList()
                else -> listOf(box.type, moov.copyOfRange(start, box.end).contentHashCode())
            }
        }
        return boxes.filter { it.type !in setOf("moov", "free", "skip") }.map { Triple(it.type, it.start, it.size) } + walk(HEADER, moov.size)
    }

    private fun withoutTimes(header: ByteArray) = header.also { putTime(it, 0, 0) }.toList()

    private fun topLevel(source: ByteSource): List<Box> {
        val boxes = ArrayList<Box>()
        var at = 0L
        while (at < source.size) {
            if (at + HEADER > source.size) unsupported("unknown data at the end of the video")
            val head = source.read(at, minOf(16, source.size - at).toInt())
            val size = when (val short = get32(head, 0)) {
                1L -> if (head.size < 16) unsupported("broken video") else (get32(head, 8) shl 32) or get32(head, 12)
                // "Until the end of the file": nothing could be added after it.
                0L -> unsupported("video without a size")
                else -> short
            }
            if (size < HEADER || size > source.size - at) unsupported("broken video")
            boxes += Box(type(head, 4), at, size)
            at += size
        }
        return boxes
    }

    private fun moov(source: ByteSource, boxes: List<Box>): ByteArray {
        val box = boxes.singleOrNull { it.type == "moov" } ?: unsupported("video without an index")
        if (box.size > MAX_INDEX) unsupported("video index too large")
        val bytes = source.read(box.start, box.size.toInt())
        if (get32(bytes, 0) != box.size) unsupported("unusual video index")
        return bytes
    }

    private val Box.end get() = (start + size).toInt()

    private fun children(b: ByteArray, from: Int, to: Int = b.size): List<Box> {
        val boxes = ArrayList<Box>()
        var at = from
        // Some files end a list with four zero bytes.
        while (at + HEADER <= to) {
            val size = get32(b, at)
            if (size < HEADER || at + size > to) unsupported("broken video index")
            boxes += Box(type(b, at + 4), at.toLong(), size)
            at += size.toInt()
        }
        return boxes
    }

    private fun rewriteMoov(old: ByteArray, change: DetailsChange): ByteArray {
        val moov = old.copyOf()
        when (val date = change.date) {
            Change.Keep -> {}
            Change.Remove -> setTimes(moov, 0)
            is Change.To -> setTimes(moov, date.value.toEpochSecond() + EPOCH_1904)
        }
        val out = ByteArrayOutputStream()
        val place = change.place
        val placeBox = (place as? Change.To)?.let { box("\u00A9xyz", locationText(it.value).toByteArray().let { t -> byteArrayOf(0, t.size.toByte(), 0x15, 0xC7.toByte()) + t }) }
        var placed = placeBox == null
        for (child in children(moov, HEADER)) {
            val bytes = moov.copyOfRange(child.start.toInt(), child.end)
            out.write(when (child.type) {
                "udta" -> {
                    val kept = ByteArrayOutputStream()
                    if (!placed) { kept.write(placeBox!!); placed = true }
                    for (item in children(bytes, HEADER)) when {
                        item.type in PLACES && place != Change.Keep -> {}
                        item.type == "meta" -> kept.write(rewriteApple(bytes.copyOfRange(item.start.toInt(), item.end), change))
                        else -> kept.write(bytes, item.start.toInt(), item.size.toInt())
                    }
                    box("udta", kept.toByteArray())
                }
                "meta" -> rewriteApple(bytes, change)
                else -> bytes
            })
        }
        if (!placed) out.write(box("udta", placeBox!!))
        return box("moov", out.toByteArray())
    }

    /** iPhone videos repeat the date and place in a list of named values. */
    private fun rewriteApple(meta: ByteArray, change: DetailsChange): ByteArray {
        val names = appleNames(meta) ?: return meta
        val lists = children(meta, listStart(meta))
        val out = ByteArrayOutputStream()
        out.write(meta, HEADER, listStart(meta) - HEADER)
        for (child in lists) {
            val bytes = meta.copyOfRange(child.start.toInt(), child.end)
            out.write(if (child.type != "ilst") bytes else {
                val kept = ByteArrayOutputStream()
                for (item in children(bytes, HEADER)) {
                    val value: Any? = when (names.getOrNull(get32(bytes, item.start.toInt() + 4).toInt() - 1)) {
                        APPLE_PLACE -> when (val p = change.place) { is Change.To -> locationText(p.value); else -> p }
                        APPLE_DATE -> when (val d = change.date) { is Change.To -> d.value.format(APPLE_FORMAT); else -> d }
                        // How precise the former place was.
                        APPLE_ACCURACY -> if (change.place == Change.Keep) Change.Keep else Change.Remove
                        else -> Change.Keep
                    }
                    when (value) {
                        Change.Keep -> kept.write(bytes, item.start.toInt(), item.size.toInt())
                        Change.Remove -> {}
                        else -> {
                            val data = box("data", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0) + value.toString().toByteArray())
                            kept.write(ByteArray(4).also { write32(it, 0, HEADER + data.size) })
                            kept.write(bytes, item.start.toInt() + 4, 4)
                            kept.write(data)
                        }
                    }
                }
                box("ilst", kept.toByteArray())
            })
        }
        return box("meta", out.toByteArray())
    }

    /** The MP4 variant of this box starts with a version number, the MOV one does not. */
    private fun listStart(meta: ByteArray) = if (meta.size >= 12 && get32(meta, HEADER) == 0L) 12 else HEADER

    /** Null when the values have no names. */
    private fun appleNames(meta: ByteArray): List<String>? {
        val keys = children(meta, listStart(meta)).firstOrNull { it.type == "keys" } ?: return null
        val names = ArrayList<String>()
        var at = keys.start.toInt() + 16
        while (at + HEADER <= keys.end) {
            val size = get32(meta, at).toInt()
            if (size < HEADER || at + size > keys.end) unsupported("broken video index")
            names += String(meta, at + HEADER, size - HEADER, Charsets.UTF_8)
            at += size
        }
        return names
    }

    private fun place(moov: ByteArray): GeoPoint? {
        val top = children(moov, HEADER)
        for (udta in top) if (udta.type == "udta") for (item in children(moov, udta.start.toInt() + HEADER, udta.end)) {
            if (item.type == "\u00A9xyz" && item.size > 12) parseLocation(String(moov, item.start.toInt() + 12, item.size.toInt() - 12))?.let { return it }
            if (item.type == "loci") {
                // A name closed by a zero, one byte for the role, then longitude and latitude in 1/65536 of a degree.
                val at = (item.start.toInt() + 14 until item.end).firstOrNull { moov[it].toInt() == 0 }?.plus(2) ?: continue
                if (at + 8 <= item.end) GeoPoint.orNull(get32(moov, at + 4).toInt() / 65536.0, get32(moov, at).toInt() / 65536.0)?.let { return it }
            }
        }
        val lists = top + top.filter { it.type == "udta" }.flatMap { children(moov, it.start.toInt() + HEADER, it.end) }
        for (box in lists) if (box.type == "meta") {
            val meta = moov.copyOfRange(box.start.toInt(), box.end)
            val index = (appleNames(meta) ?: continue).indexOf(APPLE_PLACE) + 1
            val list = children(meta, listStart(meta)).firstOrNull { it.type == "ilst" } ?: continue
            for (item in children(meta, list.start.toInt() + HEADER, list.end)) {
                if (index > 0 && get32(meta, item.start.toInt() + 4) == index.toLong() && item.size > 24) {
                    parseLocation(String(meta, item.start.toInt() + 24, item.size.toInt() - 24))?.let { return it }
                }
            }
        }
        return null
    }

    private fun setTimes(moov: ByteArray, seconds: Long) {
        fun walk(from: Int, to: Int) {
            for (box in children(moov, from, to)) when (box.type) {
                "trak", "mdia" -> walk(box.start.toInt() + HEADER, box.end)
                "mvhd", "tkhd", "mdhd" -> putTime(moov, box.start.toInt(), seconds)
            }
        }
        walk(HEADER, moov.size)
    }

    /** Creation and modification times come first in the three kinds of header, on 4 or 8 bytes. */
    private fun putTime(b: ByteArray, box: Int, seconds: Long) {
        val isLong = b[box + HEADER].toInt() == 1
        if (!isLong && seconds !in 0..0xFFFFFFFFL) unsupported("date outside what the video can hold")
        for (i in 0..1) if (isLong) {
            write32(b, box + 12 + 8 * i, (seconds ushr 32).toInt())
            write32(b, box + 16 + 8 * i, seconds.toInt())
        } else write32(b, box + 12 + 4 * i, seconds.toInt())
    }

    private fun time(b: ByteArray, box: Int) =
        if (b[box + HEADER].toInt() == 1) (get32(b, box + 12) shl 32) or get32(b, box + 16) else get32(b, box + 12)

    /** Four decimals, about ten meters: the exact length that Android writes and expects. */
    private fun locationText(point: GeoPoint) = "%+08.4f%+09.4f/".format(Locale.ROOT, point.latitude, point.longitude)

    private fun parseLocation(text: String): GeoPoint? =
        LOCATION.find(text)?.let { GeoPoint.orNull(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }

    private fun box(type: String, content: ByteArray) = ByteArray(HEADER + content.size).also {
        write32(it, 0, it.size)
        type.toByteArray(Charsets.ISO_8859_1).copyInto(it, 4)
        content.copyInto(it, HEADER)
    }

    private fun type(b: ByteArray, at: Int) = String(b, at, 4, Charsets.ISO_8859_1)
    private fun get32(b: ByteArray, i: Int): Long = (0..3).fold(0L) { v, k -> (v shl 8) or (b[i + k].toLong() and 0xFF) }
    private fun write32(b: ByteArray, i: Int, v: Int) { for (k in 0..3) b[i + k] = (v ushr (24 - 8 * k)).toByte() }

    private const val HEADER = 8
    private const val MAX_INDEX = 64_000_000L
    /** Seconds between 1904, where video dates start, and 1970. */
    private const val EPOCH_1904 = 2_082_844_800L
    private val PLACES = setOf("\u00A9xyz", "loci")
    private const val APPLE_PLACE = "com.apple.quicktime.location.ISO6709"
    private const val APPLE_ACCURACY = "com.apple.quicktime.location.accuracy.horizontal"
    private const val APPLE_DATE = "com.apple.quicktime.creationdate"
    private val APPLE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ", Locale.ROOT)
    private val LOCATION = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""")
}
