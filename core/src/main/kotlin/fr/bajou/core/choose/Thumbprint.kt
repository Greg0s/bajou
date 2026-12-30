package fr.bajou.core.choose

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A photo reduced to a few colors, to tell whether two photos show the same scene. [bytes] can be saved as is. */
class Thumbprint(val bytes: ByteArray) {
    init { require(bytes.size == SIZE * SIZE * 3) }

    /**
     * How alike two photos are, from -1 to 1. The phone moves between two photos, so the best of several shifts
     * counts. Colors matter, and a change of light does not.
     */
    fun likeness(other: Thumbprint): Float {
        var best = -1f
        for (dy in -SHIFT..SHIFT) for (dx in -SHIFT..SHIFT) best = max(best, correlation(other, dx, dy))
        return best
    }

    private fun correlation(other: Thumbprint, dx: Int, dy: Int): Float {
        var count = 0; var sumA = 0L; var sumB = 0L; var aa = 0L; var bb = 0L; var ab = 0L
        for (y in max(0, -dy) until min(SIZE, SIZE - dy)) for (x in max(0, -dx) until min(SIZE, SIZE - dx)) {
            val i = (y * SIZE + x) * 3
            val j = ((y + dy) * SIZE + x + dx) * 3
            for (c in 0..2) {
                val a = bytes[i + c].toInt() and 255
                val b = other.bytes[j + c].toInt() and 255
                count++; sumA += a; sumB += b; aa += a * a; bb += b * b; ab += a * b
            }
        }
        val spreadA = aa - sumA.toDouble() * sumA / count
        val spreadB = bb - sumB.toDouble() * sumB / count
        // Two plain photos, such as a finger on the lens, have nothing that tells them apart or together.
        if (min(spreadA, spreadB) < count * 16.0) return 0f
        return ((ab - sumA.toDouble() * sumB / count) / sqrt(spreadA * spreadB)).toFloat()
    }

    companion object {
        const val SIZE = 16
        private const val SHIFT = 3

        fun of(picture: Pixels): Thumbprint {
            val small = picture.resized(SIZE, SIZE)
            return Thumbprint(ByteArray(SIZE * SIZE * 3) { (small.argb[it / 3] shr (16 - it % 3 * 8)).toByte() })
        }
    }
}
