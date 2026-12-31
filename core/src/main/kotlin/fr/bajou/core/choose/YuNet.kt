package fr.bajou.core.choose

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The YuNet face detector (Shiqi Yu, BSD license, see `third_party/licenses`), computed here in plain Kotlin.
 *
 * It is small enough not to need an inference library. Those weigh several megabytes, and the usual ones ask for
 * internet access to send usage data, which this app refuses.
 */
class YuNet private constructor(private val weights: FloatArray) {

    /** Channels one after the other, each row by row. */
    private class Tensor(val channels: Int, val width: Int, val height: Int, val data: FloatArray = FloatArray(channels * width * height)) {
        val plane get() = width * height
    }

    /** Detections in pixels of [picture], best first, one per face. */
    fun detect(picture: Pixels): List<Detection> = Run().detect(picture)

    /** One pass. The weights are read in the order the layers run. */
    private inner class Run {
        private var at = 0

        fun detect(picture: Pixels): List<Detection> {
            var x = unit(firstLayer(input(picture)), 16)
            x = halved(x)
            x = unit(x, 16); x = unit(x, 32); x = unit(x, 32); x = unit(x, 64)
            val fine = run { x = halved(x); x = unit(x, 64); unit(x, 64) }
            val medium = unit(unit(halved(fine), 64), 64)
            val coarse = unit(unit(unit(halved(medium), 64), 64), 64)
            val mediumMerged = unit(addEnlarged(medium, coarse), 64)
            val fineMerged = unit(addEnlarged(fine, mediumMerged), 64)
            val levels = listOf(fineMerged, mediumMerged, coarse)
            // The model answers four questions, each at three scales.
            val (kinds, boxes, presences, points) = listOf(1, 4, 1, 10).map { size -> levels.map { unit(it, size, relu = false) } }
            check(at == weights.size) { "The weights do not match the network" }
            return levels.indices.flatMap { decode(8 shl it, kinds[it], presences[it], boxes[it], points[it]) }.withoutOverlaps()
        }

        /** Blue, green, red planes from 0 to 255. Sides are padded in black to a multiple of 32. */
        private fun input(picture: Pixels): Tensor {
            val out = Tensor(3, (picture.width + 31) / 32 * 32, (picture.height + 31) / 32 * 32)
            for (y in 0 until picture.height) for (x in 0 until picture.width) {
                val color = picture.argb[y * picture.width + x]
                val i = y * out.width + x
                out.data[i] = (color and 255).toFloat()
                out.data[out.plane + i] = (color shr 8 and 255).toFloat()
                out.data[2 * out.plane + i] = (color shr 16 and 255).toFloat()
            }
            return out
        }

        /** 3 × 3 filters over every channel, one pixel out of two. */
        private fun firstLayer(x: Tensor): Tensor {
            val out = Tensor(16, x.width / 2, x.height / 2)
            val filters = at.also { at += 16 * 3 * 9 }
            val biases = at.also { at += 16 }
            for (o in 0 until 16) for (oy in 0 until out.height) for (ox in 0 until out.width) {
                var sum = weights[biases + o]
                for (c in 0 until 3) for (ky in 0..2) {
                    val y = oy * 2 + ky - 1
                    if (y < 0 || y >= x.height) continue
                    for (kx in 0..2) {
                        val sx = ox * 2 + kx - 1
                        if (sx < 0 || sx >= x.width) continue
                        sum += weights[filters + (o * 3 + c) * 9 + ky * 3 + kx] * x.data[c * x.plane + y * x.width + sx]
                    }
                }
                out.data[o * out.plane + oy * out.width + ox] = max(0f, sum)
            }
            return out
        }

        /** The brick of the whole network: mixes the channels of each pixel, then filters each channel on its own. */
        private fun unit(x: Tensor, channels: Int, relu: Boolean = true) = filtered(mixed(x, channels), relu)

        private fun mixed(x: Tensor, channels: Int): Tensor {
            val out = Tensor(channels, x.width, x.height)
            val mix = at.also { at += channels * x.channels }
            val biases = at.also { at += channels }
            val plane = x.plane
            // Row by row, so that the data stays in the processor's cache. Four channels at once saves memory accesses.
            for (row in 0 until plane step x.width) for (o in 0 until channels) {
                val to = o * plane + row
                out.data.fill(weights[biases + o], to, to + x.width)
                var c = 0
                while (c < x.channels) {
                    val w = mix + o * x.channels + c
                    val from = c * plane + row
                    if (c + 4 <= x.channels) {
                        addFour(out.data, to, x.data, from, plane, x.width, weights[w], weights[w + 1], weights[w + 2], weights[w + 3])
                        c += 4
                    } else {
                        for (i in 0 until x.width) out.data[to + i] += weights[w] * x.data[from + i]
                        c++
                    }
                }
            }
            return out
        }

        private fun filtered(x: Tensor, relu: Boolean): Tensor {
            val out = Tensor(x.channels, x.width, x.height)
            val filters = at.also { at += x.channels * 9 }
            val biases = at.also { at += x.channels }
            val source = FloatArray((x.width + 2) * 3)
            for (c in 0 until x.channels) for (y in 0 until x.height) {
                // The three rows around y, with a border of zeros.
                val stride = x.width + 2
                source.fill(0f)
                for (k in 0..2) {
                    val from = c * x.plane + (y + k - 1) * x.width
                    if (y + k - 1 in 0 until x.height) x.data.copyInto(source, k * stride + 1, from, from + x.width)
                }
                filterRow(source, stride, weights, filters + c * 9, weights[biases + c], out.data, c * x.plane + y * x.width, x.width, relu)
            }
            return out
        }
    }

    companion object {
        private const val MIN_SCORE = 0.65f

        /** The model shipped with the app. */
        fun load(): YuNet {
            val bytes = checkNotNull(YuNet::class.java.getResourceAsStream("/fr/bajou/core/choose/yunet.bin")) { "The face model is missing" }.use { it.readBytes() }
            val floats = FloatArray(bytes.size / 4)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
            return YuNet(floats)
        }

        private fun addFour(
            out: FloatArray, to: Int, x: FloatArray, from: Int, plane: Int, count: Int, a: Float, b: Float, c: Float, d: Float,
        ) {
            val second = from + plane; val third = second + plane; val fourth = third + plane
            for (i in 0 until count) out[to + i] += a * x[from + i] + b * x[second + i] + c * x[third + i] + d * x[fourth + i]
        }

        private fun filterRow(
            rows: FloatArray, stride: Int, weights: FloatArray, w: Int, bias: Float, out: FloatArray, to: Int, count: Int, relu: Boolean,
        ) {
            val a = weights[w]; val b = weights[w + 1]; val c = weights[w + 2]
            val d = weights[w + 3]; val e = weights[w + 4]; val f = weights[w + 5]
            val g = weights[w + 6]; val h = weights[w + 7]; val j = weights[w + 8]
            val low = if (relu) 0f else Float.NEGATIVE_INFINITY
            val middle = stride; val last = 2 * stride
            for (i in 0 until count) {
                val sum = bias + a * rows[i] + b * rows[i + 1] + c * rows[i + 2] +
                    d * rows[middle + i] + e * rows[middle + i + 1] + f * rows[middle + i + 2] +
                    g * rows[last + i] + h * rows[last + i + 1] + j * rows[last + i + 2]
                out[to + i] = max(low, sum)
            }
        }

        /** Keeps the strongest of each square of 2 × 2. */
        private fun halved(x: Tensor): Tensor {
            val out = Tensor(x.channels, x.width / 2, x.height / 2)
            for (c in 0 until x.channels) for (y in 0 until out.height) for (i in 0 until out.width) {
                val s = c * x.plane + 2 * y * x.width + 2 * i
                out.data[c * out.plane + y * out.width + i] =
                    max(max(x.data[s], x.data[s + 1]), max(x.data[s + x.width], x.data[s + x.width + 1]))
            }
            return out
        }

        /** [fine] plus [coarse] at twice its size. */
        private fun addEnlarged(fine: Tensor, coarse: Tensor): Tensor {
            val out = Tensor(fine.channels, fine.width, fine.height)
            for (c in 0 until fine.channels) for (y in 0 until fine.height) for (x in 0 until fine.width) {
                val i = c * fine.plane + y * fine.width + x
                out.data[i] = fine.data[i] + coarse.data[c * coarse.plane + y / 2 * coarse.width + x / 2]
            }
            return out
        }

        private fun decode(stride: Int, kind: Tensor, presence: Tensor, box: Tensor, points: Tensor): List<Detection> = buildList {
            for (cell in 0 until kind.plane) {
                val score = sqrt(sigmoid(kind.data[cell]) * sigmoid(presence.data[cell]))
                if (score < MIN_SCORE) continue
                val column = cell % kind.width; val row = cell / kind.width
                val x = (box.data[cell] + column) * stride
                val y = (box.data[box.plane + cell] + row) * stride
                val halfWidth = exp(box.data[2 * box.plane + cell]) * stride / 2
                val halfHeight = exp(box.data[3 * box.plane + cell]) * stride / 2
                val marks = List(5) { p ->
                    Point((points.data[2 * p * points.plane + cell] + column) * stride, (points.data[(2 * p + 1) * points.plane + cell] + row) * stride)
                }
                add(Detection(score, Box(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight), marks))
            }
        }

        private fun sigmoid(x: Float) = 1 / (1 + exp(-x))
    }
}

data class Point(val x: Float, val y: Float)

data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val center get() = Point((left + right) / 2, (top + bottom) / 2)

    /** Shared area divided by the area of the smaller box: a face found inside another one is the same face. */
    fun overlap(other: Box): Float {
        val shared = max(0f, min(right, other.right) - max(left, other.left)) * max(0f, min(bottom, other.bottom) - max(top, other.top))
        return shared / min(width * height, other.width * other.height)
    }
}

/** [marks]: the eye on the left of the picture, the other eye, the nose, both mouth corners. */
data class Detection(val score: Float, val box: Box, val marks: List<Point>) {
    fun scaled(by: Float) =
        Detection(score, Box(box.left * by, box.top * by, box.right * by, box.bottom * by), marks.map { Point(it.x * by, it.y * by) })
}

/** The network sees the same face several times: only its best view stays. */
internal fun List<Detection>.withoutOverlaps(): List<Detection> = buildList {
    for (candidate in this@withoutOverlaps.sortedByDescending { it.score }) if (none { it.box.overlap(candidate.box) > 0.5f }) add(candidate)
}
