package fr.bajou.core

/** The Exif block of [b] between its TIFF header [start] and [end], edited in place so that nothing moves. */
internal class ExifBytes(private val b: ByteArray, private val start: Int, private val end: Int) {
    private val little = when {
        start + 8 > end -> bad()
        b[start] == 'I'.code.toByte() -> true
        b[start] == 'M'.code.toByte() -> false
        else -> bad()
    }

    private fun bad(): Nothing = throw UnsupportedJpegException("unreadable Exif")
    private fun u8(i: Int) = if (i in start until end) b[i].toInt() and 0xFF else bad()
    private fun get16(i: Int) = if (little) u8(i) or (u8(i + 1) shl 8) else (u8(i) shl 8) or u8(i + 1)
    private fun get32(i: Int) = if (little) get16(i) or (get16(i + 2) shl 16) else (get16(i) shl 16) or get16(i + 2)
    private fun put(i: Int, size: Int, v: Int) {
        for (k in 0 until size) b[i + k] = (v ushr (if (little) 8 * k else 8 * (size - 1 - k))).toByte()
    }

    /** Positions of the 12-byte entries of a directory. */
    private fun entries(offset: Int): List<Int> {
        val at = start + offset
        if (offset < 8 || at + 2 > end) bad()
        return List(get16(at)) { at + 2 + 12 * it }.onEach { if (it + 12 > end) bad() }
    }

    private val main get() = entries(get32(start + 4))
    private fun sub(tag: Int) = main.firstOrNull { get16(it) == tag }

    fun orientation(): Int = sub(0x0112)?.let { get16(it + 8) }?.takeIf { it in 1..8 } ?: 1

    fun setSize(width: Int, height: Int) {
        val exif = sub(0x8769) ?: return
        for (e in entries(get32(exif + 8))) {
            val value = when (get16(e)) { 0xA002 -> width; 0xA003 -> height; else -> continue }
            // SHORT or LONG, both stored inside the entry.
            if (get16(e + 2) == 3) put(e + 8, 2, value) else put(e + 8, 4, value)
        }
    }

    /** Zeroes every GPS value, then empties the directory. */
    fun removePlace() {
        val gps = sub(0x8825) ?: return
        val offset = get32(gps + 8)
        val all = entries(offset)
        for (e in all) {
            val size = get32(e + 4).toLong() * when (get16(e + 2)) { 1, 2, 6, 7 -> 1; 3, 8 -> 2; 4, 9, 11, 13 -> 4; 5, 10, 12 -> 8; else -> bad() }
            if (size > 4) {
                val from = start + get32(e + 8)
                if (from < start + 8 || from + size > end) bad()
                b.fill(0, from, from + size.toInt())
            }
        }
        // The count goes to zero with the entries: a reader finds a directory without anything in it.
        b.fill(0, start + offset, start + offset + 2 + 12 * all.size)
    }

    companion object {
        /** A whole APP1 segment that only says how to turn the picture. */
        fun onlyOrientation(orientation: Int): ByteArray {
            val tiff = byteArrayOf(
                'M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8,
                0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0,
            )
            val size = 2 + 6 + tiff.size
            return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, size.toByte()) + "Exif\u0000\u0000".toByteArray() + tiff
        }
    }
}
