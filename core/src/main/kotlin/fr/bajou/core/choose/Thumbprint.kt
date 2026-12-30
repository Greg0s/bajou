package fr.bajou.core.choose

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A photo reduced to a few colors, to tell whether two photos show the same scene. [bytes] can be saved as is. */
class Thumbprint(val bytes: ByteArray) {
    init { require(bytes.size == SIZE * SIZE * 3) }

    /** What each shift needs to know about one print alone. A print is compared many times, so it is kept. */
    private val parts by lazy(LazyThreadSafetyMode.PUBLICATION) { Array(SHIFTS * SHIFTS) { Part(it % SHIFTS - SHIFT, it / SHIFTS - SHIFT) } }

    /** The part of the print left once moved by [dx] and [dy], with the sum of its colors and of their squares. */
    private inner class Part(dx: Int, dy: Int) {
        val left = max(0, -dx)
        val top = max(0, -dy)
        val columns = SIZE - abs(dx)
        val rows = SIZE - abs(dy)
        val count = columns * rows * 3
        val sum: Long
        val spread: Double

        init {
            var sum = 0L
            var squares = 0L
            for (y in top until top + rows) for (i in (y * SIZE + left) * 3 until (y * SIZE + left + columns) * 3) {
                val color = bytes[i].toInt() and 255
                sum += color
                squares += color * color
            }
            this.sum = sum
            spread = squares - sum.toDouble() * sum / count
        }
    }

    /**
     * How alike two photos are, from -1 to 1. The phone moves between two photos, so the best of several shifts
     * counts. Colors matter, and a change of light does not.
     */
    fun likeness(other: Thumbprint): Float {
        var best = -1f
        // Moving one print one way is moving the other one the opposite way, which is the same part counted from the end.
        for (shift in parts.indices) best = max(best, correlation(parts[shift], other, other.parts[parts.lastIndex - shift]))
        return best
    }

    private fun correlation(part: Part, other: Thumbprint, otherPart: Part): Float {
        // Two plain photos, such as a finger on the lens, have nothing that tells them apart or together.
        if (min(part.spread, otherPart.spread) < part.count * 16.0) return 0f
        val width = part.columns * 3
        var products = 0
        for (y in 0 until part.rows) {
            val i = ((part.top + y) * SIZE + part.left) * 3
            val j = ((otherPart.top + y) * SIZE + otherPart.left) * 3
            for (k in 0 until width) products += (bytes[i + k].toInt() and 255) * (other.bytes[j + k].toInt() and 255)
        }
        return ((products - part.sum.toDouble() * otherPart.sum / part.count) / sqrt(part.spread * otherPart.spread)).toFloat()
    }

    companion object {
        const val SIZE = 16
        private const val SHIFT = 3
        private const val SHIFTS = 2 * SHIFT + 1

        fun of(picture: Pixels): Thumbprint {
            val small = picture.resized(SIZE, SIZE)
            return Thumbprint(ByteArray(SIZE * SIZE * 3) { (small.argb[it / 3] shr (16 - it % 3 * 8)).toByte() })
        }
    }
}
