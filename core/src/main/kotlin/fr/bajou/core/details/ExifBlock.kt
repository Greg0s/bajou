package fr.bajou.core.details

import fr.bajou.core.map.GeoPoint
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Edits the Exif data of a photo in place.
 *
 * Nothing already there moves: new values go at the end, and only the entries that point to them change. Camera makers
 * store private notes that break when they are moved, which is why most tools damage them.
 */
class ExifBlock private constructor(private var b: ByteArray) {
    private class Entry(val at: Int, val tag: Int, val type: Int, val count: Int, val valueAt: Int, val valueSize: Int)
    private class Value(val tag: Int, val type: Int, val count: Int, val bytes: ByteArray)

    private val little = when {
        b.size < 8 -> unsupported("Exif too short")
        b[0] == 'I'.code.toByte() && b[1] == 'I'.code.toByte() -> true
        b[0] == 'M'.code.toByte() && b[1] == 'M'.code.toByte() -> false
        else -> unsupported("unknown Exif byte order")
    }

    init { if (get16(2) != 42) unsupported("not Exif data") }

    fun bytes(): ByteArray = b

    fun details(): Details {
        val exif = pointer(EXIF)
        val local = exif?.let { ascii(it, DATE_ORIGINAL) }?.let(::parseDate)
        val offset = exif?.let { ascii(it, OFFSET_ORIGINAL) }?.let(::parseOffset)
        return Details(local?.let { DateTaken(it, offset?.let(it::toInstant)) }, place())
    }

    fun edit(change: DetailsChange) {
        when (val date = change.date) {
            Change.Keep -> {}
            Change.Remove -> removeDate()
            is Change.To -> setDate(date.value)
        }
        when (val place = change.place) {
            Change.Keep -> {}
            Change.Remove -> removePlace()
            is Change.To -> setPlace(place.value)
        }
    }

    /** Everything that an edit must leave as it was. Its order means nothing: many Android apps do not sort it, an edit does. */
    fun untouched(): List<Any> {
        val main = sorted(ifd0)
        return main.filter { it.tag !in setOf(DATE, EXIF, GPS) }.map(::describe) +
            pointer(EXIF)?.let { exif -> sorted(exif).filter { it.tag !in EXIF_DATES && it.tag != EXIF_VERSION }.map(::describe) }.orEmpty() +
            // The preview picture inside the Exif data.
            nextIfd(ifd0).let { next -> if (next == 0) emptyList() else entries(next).map(::describe) }
    }

    private fun sorted(ifd: Int) = entries(ifd).sortedBy { it.tag }

    private fun describe(e: Entry): Any = Triple(e.tag, e.type, b.copyOfRange(e.valueAt, e.valueAt + e.valueSize).toList())

    private fun setDate(date: OffsetDateTime) {
        val exif = pointer(EXIF) ?: create(EXIF, listOf(Value(EXIF_VERSION, UNDEFINED, 4, "0232".toByteArray())))
        val text = ascii(date.format(DATE_FORMAT))
        val offset = ascii(if (date.offset == ZoneOffset.UTC) "+00:00" else date.offset.id.take(6))
        remove(exif, setOf(SUBSEC, SUBSEC_ORIGINAL, SUBSEC_DIGITIZED))
        set({ ifd0 }, { put32(4, it) }, listOf(Value(DATE, ASCII, text.size, text)))
        set({ pointer(EXIF)!! }, { put32(entries(ifd0).first { e -> e.tag == EXIF }.valueAt, it) }, listOf(
            Value(DATE_ORIGINAL, ASCII, text.size, text), Value(DATE_DIGITIZED, ASCII, text.size, text),
            Value(OFFSET, ASCII, offset.size, offset), Value(OFFSET_ORIGINAL, ASCII, offset.size, offset),
            Value(OFFSET_DIGITIZED, ASCII, offset.size, offset),
        ))
        removeSatelliteDate()
    }

    private fun removeDate() {
        remove(ifd0, setOf(DATE))
        pointer(EXIF)?.let { remove(it, EXIF_DATES) }
        removeSatelliteDate()
    }

    /** The time given by satellites would contradict the new date. */
    private fun removeSatelliteDate() { pointer(GPS)?.let { remove(it, setOf(GPS_TIME, GPS_DATE)) } }

    private fun setPlace(point: GeoPoint) {
        val version = Value(GPS_VERSION, BYTE, 4, byteArrayOf(2, 3, 0, 0))
        val gps = pointer(GPS) ?: create(GPS, listOf(version))
        // Altitude, direction, speed or place name belong to the former place.
        remove(gps, entries(gps).map { it.tag }.toSet() - setOf(GPS_VERSION, 1, 2, 3, 4, GPS_TIME, GPS_DATE))
        set({ pointer(GPS)!! }, { put32(entries(ifd0).first { e -> e.tag == GPS }.valueAt, it) }, listOf(
            Value(1, ASCII, 2, ascii(if (point.latitude < 0) "S" else "N")), Value(2, RATIONAL, 3, degrees(point.latitude)),
            Value(3, ASCII, 2, ascii(if (point.longitude < 0) "W" else "E")), Value(4, RATIONAL, 3, degrees(point.longitude)),
        ))
    }

    private fun removePlace() {
        val gps = pointer(GPS) ?: return
        remove(gps, entries(gps).map { it.tag }.toSet())
        remove(ifd0, setOf(GPS))
    }

    private fun place(): GeoPoint? {
        val gps = pointer(GPS)?.let(::entries) ?: return null
        fun value(tag: Int, reference: Int, negative: Char): Double? {
            val e = gps.firstOrNull { it.tag == tag && it.type == RATIONAL && it.count == 3 } ?: return null
            var total = 0.0
            for (i in 0..2) {
                val over = get32(e.valueAt + 8 * i + 4).toLong() and 0xFFFFFFFFL
                // Some cameras write 0/0 for the parts they leave out, or for everything when there is no signal.
                if (over == 0L) if (i == 0) return null else continue
                total += (get32(e.valueAt + 8 * i).toLong() and 0xFFFFFFFFL) / over.toDouble() / POWERS[i]
            }
            val side = gps.firstOrNull { it.tag == reference }?.let { b[it.valueAt].toInt().toChar().uppercaseChar() }
            return if (side == negative) -total else total
        }
        return GeoPoint.orNull(value(2, 1, 'S') ?: return null, value(4, 3, 'W') ?: return null)
    }

    private fun degrees(value: Double): ByteArray {
        // Seconds to four decimals: better than one centimeter.
        val units = (abs(value) * 3600 * 10_000).roundToLong()
        val parts = longArrayOf(units / 36_000_000, 1, units / 600_000 % 60, 1, units % 600_000, 10_000)
        return ByteArray(24).also { out -> parts.forEachIndexed { i, v -> write32(out, 4 * i, v.toInt()) } }
    }

    private val ifd0 get() = get32(4)
    private fun pointer(tag: Int): Int? = entries(ifd0).firstOrNull { it.tag == tag && it.type == LONG && it.count == 1 }?.let { get32(it.valueAt) }
    private fun nextIfd(ifd: Int) = get32(ifd + 2 + 12 * get16(ifd))

    private fun entries(ifd: Int): List<Entry> {
        if (ifd < 8 || ifd + 2 > b.size) unsupported("broken Exif data")
        val count = get16(ifd)
        if (ifd + 2 + 12 * count + 4 > b.size) unsupported("broken Exif data")
        return List(count) { i ->
            val at = ifd + 2 + 12 * i
            val type = get16(at + 2)
            val number = get32(at + 4)
            val size = number.toLong() * (SIZES.getOrNull(type) ?: unsupported("unknown Exif type $type"))
            val valueAt = if (size <= 4) at + 8 else get32(at + 8)
            if (number < 0 || valueAt < 8 || valueAt + size > b.size) unsupported("broken Exif data")
            Entry(at, get16(at), type, number, valueAt, size.toInt())
        }
    }

    private fun ascii(ifd: Int, tag: Int): String? =
        entries(ifd).firstOrNull { it.tag == tag && it.type == ASCII }?.let { String(b, it.valueAt, it.valueSize, Charsets.US_ASCII).trimEnd('\u0000', ' ') }

    /** Erases entries and their values. The list shrinks where it is, so nothing moves. */
    private fun remove(ifd: Int, tags: Set<Int>) {
        val (gone, kept) = entries(ifd).partition { it.tag in tags }
        if (gone.isEmpty()) return
        for (e in gone) b.fill(0, e.valueAt, e.valueAt + e.valueSize)
        val next = nextIfd(ifd)
        val rows = kept.map { b.copyOfRange(it.at, it.at + 12) }
        val end = ifd + 2 + 12 * (gone.size + kept.size) + 4
        b.fill(0, ifd, end)
        put16(ifd, kept.size)
        rows.forEachIndexed { i, row -> row.copyInto(b, ifd + 2 + 12 * i) }
        put32(ifd + 2 + 12 * kept.size, next)
    }

    private fun set(ifd: () -> Int, moveTo: (Int) -> Unit, values: List<Value>) {
        val present = entries(ifd()).groupBy { it.tag }
        val fresh = values.filter { v ->
            val e = present[v.tag]?.singleOrNull()
            val fits = e != null && e.type == v.type && e.count == v.count
            if (fits) v.bytes.copyInto(b, e.valueAt)
            !fits
        }
        if (fresh.isEmpty()) return
        val next = nextIfd(ifd())
        val kept = entries(ifd()).filter { e -> fresh.none { it.tag == e.tag } }.map { it.tag to b.copyOfRange(it.at, it.at + 12) }
        val rows = (kept + fresh.map { it.tag to row(it) }).sortedBy { it.first }.map { it.second }
        moveTo(append(list(rows, next)))
    }

    private fun create(tag: Int, values: List<Value>): Int {
        val at = append(list(values.map(::row), next = 0))
        set({ ifd0 }, { put32(4, it) }, listOf(Value(tag, LONG, 1, ByteArray(4).also { write32(it, 0, at) })))
        return at
    }

    private fun row(v: Value) = ByteArray(12).also { row ->
        write16(row, 0, v.tag); write16(row, 2, v.type); write32(row, 4, v.count)
        if (v.bytes.size <= 4) v.bytes.copyInto(row, 8) else write32(row, 8, append(v.bytes))
    }

    private fun list(rows: Collection<ByteArray>, next: Int) = ByteArray(2 + 12 * rows.size + 4).also { out ->
        write16(out, 0, rows.size)
        rows.forEachIndexed { i, row -> row.copyInto(out, 2 + 12 * i) }
        write32(out, out.size - 4, next)
    }

    /** Adds bytes at the end, on an even position as the format asks. */
    private fun append(bytes: ByteArray): Int {
        val at = b.size + b.size % 2
        b = b.copyOf(at + bytes.size)
        bytes.copyInto(b, at)
        return at
    }

    private fun get16(i: Int) = if (little) u8(i) or (u8(i + 1) shl 8) else (u8(i) shl 8) or u8(i + 1)
    private fun get32(i: Int) = if (little) get16(i) or (get16(i + 2) shl 16) else (get16(i) shl 16) or get16(i + 2)
    private fun u8(i: Int) = b[i].toInt() and 0xFF
    private fun put16(i: Int, v: Int) = write16(b, i, v)
    private fun put32(i: Int, v: Int) = write32(b, i, v)
    private fun write16(out: ByteArray, i: Int, v: Int) { for (k in 0..1) out[i + k] = (v ushr (if (little) 8 * k else 8 - 8 * k)).toByte() }
    private fun write32(out: ByteArray, i: Int, v: Int) { for (k in 0..3) out[i + k] = (v ushr (if (little) 8 * k else 24 - 8 * k)).toByte() }

    companion object {
        /** Works on a copy of [bytes]. */
        fun of(bytes: ByteArray) = ExifBlock(bytes.copyOf())

        /** For a photo that has no Exif data yet. */
        fun empty() = ExifBlock(byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, 0, 0, 0, 0, 0, 0))

        private const val BYTE = 1
        private const val ASCII = 2
        private const val LONG = 4
        private const val RATIONAL = 5
        private const val UNDEFINED = 7
        private val SIZES = listOf(null, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8, 4)
        private val POWERS = doubleArrayOf(1.0, 60.0, 3600.0)

        private const val DATE = 0x0132
        private const val EXIF = 0x8769
        private const val GPS = 0x8825
        private const val EXIF_VERSION = 0x9000
        private const val DATE_ORIGINAL = 0x9003
        private const val DATE_DIGITIZED = 0x9004
        private const val OFFSET = 0x9010
        private const val OFFSET_ORIGINAL = 0x9011
        private const val OFFSET_DIGITIZED = 0x9012
        private const val SUBSEC = 0x9290
        private const val SUBSEC_ORIGINAL = 0x9291
        private const val SUBSEC_DIGITIZED = 0x9292
        private val EXIF_DATES = setOf(
            DATE_ORIGINAL, DATE_DIGITIZED, OFFSET, OFFSET_ORIGINAL, OFFSET_DIGITIZED, SUBSEC, SUBSEC_ORIGINAL, SUBSEC_DIGITIZED,
        )
        private const val GPS_VERSION = 0
        private const val GPS_TIME = 7
        private const val GPS_DATE = 0x1D

        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
        private fun ascii(text: String) = (text + "\u0000").toByteArray(Charsets.US_ASCII)

        /** Null for the blank or zero dates written by cameras that were never set. */
        private fun parseDate(text: String): LocalDateTime? = try { LocalDateTime.parse(text.take(19), DATE_FORMAT).takeIf { it.year > 0 } } catch (_: DateTimeException) { null }
        private fun parseOffset(text: String): ZoneOffset? = try { ZoneOffset.of(text.trim()) } catch (_: DateTimeException) { null }
    }
}
