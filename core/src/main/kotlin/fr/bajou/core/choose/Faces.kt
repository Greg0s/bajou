package fr.bajou.core.choose

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A face seen in a photo. Lengths are fractions of the photo's longest side, so that they do not depend on the size
 * at which it was read.
 */
class Face internal constructor(
    val box: Box,
    /** The square to show, wide enough for the hair and the chin. Always inside the photo. */
    val closeUp: Box,
    /** The face in gray, turned upright and brought to one size, to compare it with another view of it. */
    internal val portrait: Portrait,
)

/** Finds the faces of a photo, left to right. */
class FaceDetector(private val model: YuNet = YuNet.load()) {

    /** [photo] is best read at about [READ_SIDE] pixels. */
    fun faces(photo: Pixels): List<Face> {
        val longest = max(photo.width, photo.height).toFloat()
        // The model misses faces larger than about 300 pixels, so a second, smaller view catches the selfies.
        val seen = listOf(640, 256).flatMap { side ->
            val view = photo.shrunkTo(side)
            model.detect(view).map { it.scaled(longest / max(view.width, view.height)) }
        }.withoutOverlaps()
        val largest = seen.maxOfOrNull { it.box.height } ?: return emptyList()
        // People far behind are passers-by, not the subject.
        return seen.filter { it.box.height >= largest * 0.3f }.sortedBy { it.box.center.x }.map { found ->
            val unit = found.scaled(1 / longest)
            Face(unit.box, closeUp(unit.box, photo.width / longest, photo.height / longest), portrait(photo, found))
        }
    }

    companion object { const val READ_SIDE = 1280 }
}

internal fun closeUp(face: Box, width: Float, height: Float): Box {
    val side = min(max(face.width, face.height) * 1.6f, min(width, height))
    val left = (face.center.x - side / 2).coerceIn(0f, width - side)
    val top = (face.center.y - side * 0.52f).coerceIn(0f, height - side)
    return Box(left, top, left + side, top + side)
}

/** [SIZE] × [SIZE] brightness values. */
class Portrait internal constructor(private val luma: FloatArray) {

    /** A small move of a portrait over another: a shift in cells, a zoom, and a turn in radians. */
    private class Move(val dx: Float, val dy: Float, val zoom: Float, val turn: Float)

    /** How alike the whole faces are, from -1 to 1. */
    internal fun likeness(other: Portrait): Float = correlation(other, FACE, bestMove(other), 2)

    /**
     * How much the eyes or the mouth differ, from 0 (same) to about 1. The larger of the two counts: closed eyes
     * must show even above the same smile. Laying the first over the second can succeed where the opposite fails.
     */
    internal fun changeFrom(other: Portrait): Float = min(changeOver(other), other.changeOver(this))

    private fun changeOver(other: Portrait): Float {
        val move = bestMove(other)
        return max(difference(other, EYES, move), difference(other, MOUTH, move))
    }

    /** The marks found by the model move a little from photo to photo: first lay one face exactly over the other. */
    private fun bestMove(other: Portrait): Move {
        var best = Move(0f, 0f, 1f, 0f)
        var likeness = -1f
        fun search(shifts: List<Float>, zooms: List<Float>, turns: List<Float>, step: Int) {
            val from = best
            for (zoom in zooms) for (turn in turns) for (dy in shifts) for (dx in shifts) {
                val move = Move(from.dx + dx, from.dy + dy, from.zoom * zoom, from.turn + turn)
                val now = correlation(other, FACE, move, step)
                if (now > likeness) { likeness = now; best = move }
            }
        }
        search(listOf(0f, -3f, -1.5f, 1.5f, 3f), listOf(1f, 0.88f, 1.14f), listOf(0f, -0.12f, 0.12f), 3)
        likeness = -1f
        search(listOf(0f, -0.75f, 0.75f), listOf(1f, 0.94f, 1.06f), listOf(0f, -0.06f, 0.06f), 2)
        likeness = -1f
        search(listOf(0f, -0.35f, 0.35f), listOf(1f, 0.97f, 1.03f), listOf(0f, -0.03f, 0.03f), 1)
        return best
    }

    private fun difference(other: Portrait, rows: IntRange, move: Move): Float {
        var best = -1f
        for (dy in -1..1) for (dx in -1..1) {
            best = max(best, correlation(other, rows, Move(move.dx + dx * 0.7f, move.dy + dy * 0.7f, move.zoom, move.turn), 1))
        }
        return 1 - best
    }

    /** Ignores a change of light, which moves every pixel in the same way. */
    private fun correlation(other: Portrait, rows: IntRange, move: Move, step: Int): Float {
        val middle = (SIZE - 1) / 2f
        val c = cos(move.turn) * move.zoom; val s = sin(move.turn) * move.zoom
        var count = 0; var sumA = 0f; var sumB = 0f; var aa = 0f; var bb = 0f; var ab = 0f
        for (y in rows step step) for (x in 5 until SIZE - 5 step step) {
            val a = luma[y * SIZE + x]
            val u = x - middle; val v = y - middle
            val b = other.at(middle + move.dx + u * c - v * s, middle + move.dy + u * s + v * c)
            count++; sumA += a; sumB += b; aa += a * a; bb += b * b; ab += a * b
        }
        val spread = sqrt(max(0f, aa - sumA * sumA / count) * max(0f, bb - sumB * sumB / count))
        // Without any contrast on either side there is nothing to compare.
        return if (spread < count * 4f) 1f else (ab - sumA * sumB / count) / spread
    }

    private fun at(x: Float, y: Float): Float {
        val cx = x.coerceIn(0f, SIZE - 1.001f); val cy = y.coerceIn(0f, SIZE - 1.001f)
        val i = cy.toInt() * SIZE + cx.toInt()
        val fx = cx - cx.toInt(); val fy = cy - cy.toInt()
        return (luma[i] * (1 - fx) + luma[i + 1] * fx) * (1 - fy) + (luma[i + SIZE] * (1 - fx) + luma[i + SIZE + 1] * fx) * fy
    }

    internal companion object {
        const val SIZE = 40
        const val EYE_LINE = 14f
        const val EYE_GAP = 17f
        private val FACE = 4..36
        private val EYES = 8..20
        private val MOUTH = 24..37
    }
}

/** Turns the face upright, with both eyes always at the same place. */
internal fun portrait(photo: Pixels, face: Detection): Portrait {
    val (left, right) = face.marks
    var tilt = atan2(right.y - left.y, right.x - left.x)
    if (abs(tilt) > PI / 2) tilt = 0f
    // On a face seen from the side the eyes come close: the size of the box keeps the scale plausible.
    val gap = max(hypot(right.x - left.x, right.y - left.y), face.box.width * 0.3f)
    val step = gap / Portrait.EYE_GAP
    val middleX = (left.x + right.x) / 2; val middleY = (left.y + right.y) / 2
    val out = FloatArray(Portrait.SIZE * Portrait.SIZE)
    for (y in 0 until Portrait.SIZE) for (x in 0 until Portrait.SIZE) {
        val u = (x - (Portrait.SIZE - 1) / 2f) * step; val v = (y - Portrait.EYE_LINE) * step
        var sum = 0f
        // Four samples per point: enough against noise at the sizes read here.
        for (sy in 0..1) for (sx in 0..1) {
            val su = u + (sx - 0.5f) * step / 2; val sv = v + (sy - 0.5f) * step / 2
            sum += photo.luma(middleX + su * cos(tilt) - sv * sin(tilt), middleY + su * sin(tilt) + sv * cos(tilt))
        }
        out[y * Portrait.SIZE + x] = sum / 4
    }
    return Portrait(out)
}
