package fr.bajou.core.details

import fr.bajou.core.details.Mp4Details.Box
import fr.bajou.core.details.Mp4Details.HEADER
import fr.bajou.core.details.Mp4Details.box
import fr.bajou.core.details.Mp4Details.children
import fr.bajou.core.details.Mp4Details.end
import fr.bajou.core.details.Mp4Details.get32
import fr.bajou.core.details.Mp4Details.type
import fr.bajou.core.details.Mp4Details.write32
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * The tracks of a video that are neither picture nor sound: the movements of the phone, a time code, subtitles.
 * Encoders leave them out. They are copied byte for byte, with their own clock, at the end of the new video.
 */
object ExtraTracks {
    /** Their weight, zero without any. Refuses a video whose extra tracks could not be copied. */
    fun bytes(video: ByteSource): Long = guarded { Movie(video).extras.sumOf { track -> track.chunks.sumOf { it.size } } }

    /** Adds to [target] the extra tracks of [source]. Nothing is written when one of them is unusual. */
    fun copy(source: ByteSource, target: EditableFile): Unit = guarded {
        val from = Movie(source)
        if (from.extras.isEmpty()) return@guarded
        val to = Movie(target)
        if (to.extras.isNotEmpty()) unsupported("extra tracks in the new video already")
        // The new number of each track: the picture and the sound keep the one they have now.
        val numbers = HashMap<Long, Long>()
        for (kind in listOf("vide", "soun")) {
            val old = from.tracks.filter { it.kind == kind }
            val new = to.tracks.filter { it.kind == kind }
            if (old.size > 1 || new.size > 1) unsupported("several tracks of a kind")
            if (old.size == 1 && new.size == 1) numbers[old[0].number] = new[0].number
        }
        var next = to.tracks.maxOf { it.number } + 1
        for (track in from.extras) numbers[track.number] = next++

        val index = boxes(to.boxes, "moov").single()
        val isLast = to.boxes.last() === index
        val start = if (isLast) index.start else target.size
        // Tables first: they refuse what is unusual before anything is written.
        val total = from.extras.sumOf { track -> track.chunks.sumOf { it.size } }
        if (total > 0xFFFFFFF0L - HEADER) unsupported("extra tracks too large")
        var at = start + HEADER
        val added = from.extras.map { track ->
            val places = track.chunks.map { chunk -> at.also { at += chunk.size } }
            track.moved(places, numbers, from.clock, to.clock)
        }
        val moov = to.with(added, numbers, from, next)

        target.write(start, ByteArray(HEADER).also { write32(it, 0, (total + HEADER).toInt()); "mdat".toByteArray().copyInto(it, 4) })
        at = start + HEADER
        for (track in from.extras) for (chunk in track.chunks) {
            var done = 0L
            while (done < chunk.size) {
                val part = source.read(chunk.start + done, minOf(chunk.size - done, 1 shl 20).toInt())
                target.write(at, part)
                at += part.size; done += part.size
            }
        }
        target.write(at, moov)
        if (target.size > at + moov.size) target.resize(at + moov.size)
        if (!isLast) target.write(index.start + 4, "free".toByteArray())
        target.sync()
    }

    /** Whether [b] has the extra tracks of [a]: same content, same clock, same description. */
    fun same(a: ByteSource, b: ByteSource): Boolean = guarded {
        fun all(source: ByteSource) = Movie(source).extras.map { it.fingerprint(source) }
        all(a) == all(b)
    }

    private class Chunk(val start: Long, val size: Long)

    private fun boxes(all: List<Box>, type: String) = all.filter { it.type == type }

    private class Movie(source: ByteSource) {
        val boxes = Mp4Details.topLevel(source)
        val moov = Mp4Details.moov(source, boxes)
        private val top = children(moov, HEADER)
        val tracks = top.filter { it.type == "trak" }.map { Track(moov.copyOfRange(it.start.toInt(), it.end), source.size) }
        val extras = tracks.filter { it.kind != "vide" && it.kind != "soun" }
        private val header = top.single { it.type == "mvhd" }

        /** Units in a second, for the length of the tracks. */
        val clock = get32(moov, header.start.toInt() + if (moov[header.start.toInt() + HEADER].toInt() == 1) 28 else 20)

        init { if (clock == 0L || boxes(boxes, "moof").isNotEmpty() || top.any { it.type == "mvex" }) unsupported("video in fragments") }

        /** The index with the tracks [added], and the links of the picture and the sound to them. */
        fun with(added: List<ByteArray>, numbers: Map<Long, Long>, from: Movie, next: Long): ByteArray {
            val out = ByteArrayOutputStream()
            var i = 0
            var left = tracks.size
            for (child in top) {
                val bytes = moov.copyOfRange(child.start.toInt(), child.end)
                if (child === header) write32(bytes, bytes.size - 4, next.toInt())
                if (child.type != "trak") { out.write(bytes); continue }
                val track = tracks[i++]
                val links = from.tracks.firstOrNull { it.kind == track.kind }?.links(numbers)
                out.write(if (links == null) bytes else box("trak", bytes.copyOfRange(HEADER, bytes.size) + links))
                if (--left == 0) added.forEach(out::write)
            }
            return box("moov", out.toByteArray())
        }
    }

    /** [b] is the whole description of a track. */
    private class Track(val b: ByteArray, fileSize: Long) {
        private fun find(path: List<String>): Box? {
            var inside = 0 until b.size
            var found: Box? = null
            for (name in path) {
                found = children(b, inside.first + HEADER, inside.last + 1).filter { it.type == name }.let { if (it.size > 1) unsupported("two $name") else it.firstOrNull() } ?: return null
                inside = found.start.toInt() until found.end
            }
            return found
        }
        private fun need(vararg path: String) = find(path.asList()) ?: unsupported("track without ${path.last()}")

        private val head = need("tkhd").start.toInt()
        private val isLong = b[head + HEADER].toInt() == 1
        private val numberAt = head + if (isLong) 28 else 20
        val number = get32(b, numberAt)
        val kind = need("mdia", "hdlr").let { type(b, it.start.toInt() + 16) }

        private fun table(name: String) = need("mdia", "minf", "stbl", name)
        private val offsets by lazy { find(listOf("mdia", "minf", "stbl", "stco")) ?: table("co64") }

        /** Where the content is, piece by piece. */
        val chunks: List<Chunk> by lazy {
            val dref = need("mdia", "minf", "dinf", "dref")
            // Flag 1: the content is in this file.
            for (place in children(b, dref.start.toInt() + 16, dref.end)) if (get32(b, place.start.toInt() + HEADER) and 1 != 1L) unsupported("track kept in another file")
            val sizes = table("stsz").start.toInt()
            val same = get32(b, sizes + 12)
            val samples = get32(b, sizes + 16)
            if (samples > MAX_SAMPLES) unsupported("track too long")
            val places = offsets.start.toInt()
            val wide = offsets.type == "co64"
            val count = get32(b, places + 12).toInt()
            val runs = table("stsc").start.toInt()
            val runCount = get32(b, runs + 12).toInt()
            var run = 0
            var sample = 0
            val found = (0 until count).map { i ->
                while (run + 1 < runCount && get32(b, runs + 16 + 12 * (run + 1)) <= i + 1) run++
                val inside = get32(b, runs + 16 + 12 * run + 4)
                if (sample + inside > samples) unsupported("broken track")
                var size = 0L
                repeat(inside.toInt()) { size += if (same > 0) same else get32(b, sizes + 20 + 4 * sample); sample++ }
                val start = if (wide) (get32(b, places + 16 + 8 * i) shl 32) or get32(b, places + 20 + 8 * i) else get32(b, places + 16 + 4 * i)
                if (start < 0 || start + size > fileSize) unsupported("broken track")
                Chunk(start, size)
            }
            if (sample.toLong() != samples) unsupported("broken track")
            found
        }

        /** The same track with its content at [places]. */
        fun moved(places: List<Long>, numbers: Map<Long, Long>, oldClock: Long, newClock: Long): ByteArray {
            val copy = b.copyOf()
            write32(copy, numberAt, numbers.getValue(number).toInt())
            fun rescale(at: Int, wide: Boolean) {
                val old = if (wide) (get32(copy, at) shl 32) or get32(copy, at + 4) else get32(copy, at)
                if (old == (if (wide) -1L else 0xFFFFFFFFL)) return // Unknown length.
                val new = Math.multiplyExact(old, newClock) / oldClock
                if (wide) { write32(copy, at, (new ushr 32).toInt()); write32(copy, at + 4, new.toInt()) }
                else if (new > 0xFFFFFFFEL) unsupported("track too long") else write32(copy, at, new.toInt())
            }
            rescale(head + if (isLong) 36 else 28, isLong)
            find(listOf("edts", "elst"))?.let { edits ->
                val from = edits.start.toInt()
                val wide = copy[from + HEADER].toInt() == 1
                repeat(get32(copy, from + 12).toInt()) { rescale(from + 16 + it * if (wide) 20 else 12, wide) }
            }
            val table = ByteArray(HEADER + 8 * places.size)
            write32(table, 4, places.size)
            places.forEachIndexed { i, place -> write32(table, 8 + 8 * i, (place ushr 32).toInt()); write32(table, 12 + 8 * i, place.toInt()) }
            val out = rebuilt(copy, 0, copy.size) { type, bytes ->
                when (type) {
                    "stco", "co64" -> box("co64", table)
                    "tref" -> relinked(bytes, numbers)
                    else -> bytes
                }
            }
            return out
        }

        private fun rebuilt(from: ByteArray, start: Int, end: Int, change: (String, ByteArray) -> ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            for (child in children(from, start + HEADER, end)) out.write(
                if (child.type in setOf("mdia", "minf", "stbl")) rebuilt(from, child.start.toInt(), child.end, change)
                else change(child.type, from.copyOfRange(child.start.toInt(), child.end)),
            )
            return box(type(from, start + 4), out.toByteArray())
        }

        private fun relinked(tref: ByteArray, numbers: Map<Long, Long>) = tref.copyOf().also { copy ->
            for (link in children(tref, HEADER)) for (at in link.start.toInt() + HEADER until link.end step 4) {
                val old = get32(tref, at)
                if (old != 0L) write32(copy, at, (numbers[old] ?: unsupported("link to a lost track")).toInt())
            }
        }

        fun links(numbers: Map<Long, Long>) = find(listOf("tref"))?.let { relinked(b.copyOfRange(it.start.toInt(), it.end), numbers) }

        fun fingerprint(source: ByteSource): List<Any> {
            val digest = MessageDigest.getInstance("SHA-256")
            for (chunk in chunks) {
                var done = 0L
                while (done < chunk.size) source.read(chunk.start + done, minOf(chunk.size - done, 1 shl 20).toInt()).let { digest.update(it); done += it.size }
            }
            val stbl = need("mdia", "minf", "stbl")
            return listOf(kind, digest.digest().asList(), b.copyOfRange(need("mdia", "mdhd").start.toInt(), need("mdia", "mdhd").end).asList()) +
                children(b, stbl.start.toInt() + HEADER, stbl.end).filter { it.type != "stco" && it.type != "co64" }.map { b.copyOfRange(it.start.toInt(), it.end).asList() }
        }
    }

    private const val MAX_SAMPLES = 10_000_000L

    private fun <T> guarded(work: () -> T): T = try { work() } catch (e: IndexOutOfBoundsException) { unsupported("damaged video: $e") }
        catch (e: IllegalArgumentException) { unsupported("damaged video: $e") } catch (e: ArithmeticException) { unsupported("damaged video: $e") }
        catch (e: NoSuchElementException) { unsupported("damaged video: $e") }
}
