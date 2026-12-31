package fr.bajou.core.copies

import fr.bajou.core.details.ByteSource
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.min

/** What a few parts of a file look like. Two files with the same content always have the same one; [sameContent] proves the reverse. */
data class Fingerprint(val hex: String)

private const val EDGE = 65_536
private const val INSIDE = 16_384
private const val INSIDE_PARTS = 4
private const val STEP = 1 shl 18

/**
 * Reads at most 192 KB, whatever the size of the file. Both ends count most: photos keep their date and place at the start,
 * videos often at the end.
 */
fun fingerprint(source: ByteSource): Fingerprint {
    val digest = MessageDigest.getInstance("SHA-256")
    val size = source.size
    digest.update(ByteBuffer.allocate(8).putLong(size).array())
    fun add(offset: Long, count: Long) = digest.update(source.read(offset, count.toInt()))
    if (size <= 2 * EDGE + INSIDE_PARTS * INSIDE) add(0, size) else {
        add(0, EDGE.toLong())
        for (part in 1..INSIDE_PARTS) add(EDGE + (size - 2 * EDGE - INSIDE) * part / (INSIDE_PARTS + 1), INSIDE.toLong())
        add(size - EDGE, EDGE.toLong())
    }
    return Fingerprint(digest.digest().joinToString("") { "%02x".format(it) })
}

/** Compares every byte, and stops at the first difference. */
fun sameContent(a: ByteSource, b: ByteSource, keepGoing: () -> Unit = {}): Boolean {
    val size = a.size
    if (size != b.size) return false
    var offset = 0L
    while (offset < size) {
        keepGoing()
        val count = min(STEP.toLong(), size - offset).toInt()
        if (!a.read(offset, count).contentEquals(b.read(offset, count))) return false
        offset += count
    }
    return true
}
