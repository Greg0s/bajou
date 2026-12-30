package fr.bajou.core.choose

import kotlin.math.max
import kotlin.math.min

/** A decoded picture, one ARGB color per pixel, row by row. */
class Pixels(val width: Int, val height: Int, val argb: IntArray) {
    init { require(width > 0 && height > 0 && argb.size == width * height) }

    /** Shrinks by averaging, which keeps small faces readable. Never enlarges. */
    fun shrunkTo(side: Int): Pixels {
        val longest = max(width, height)
        if (longest <= side) return this
        return resized(max(1, width * side / longest), max(1, height * side / longest))
    }

    /** Each new pixel is the average of the pixels it covers. Meant for shrinking. */
    fun resized(toWidth: Int, toHeight: Int): Pixels {
        val out = IntArray(toWidth * toHeight)
        for (y in 0 until toHeight) {
            val top = y * height / toHeight
            val bottom = max(top + 1, (y + 1) * height / toHeight)
            for (x in 0 until toWidth) {
                val left = x * width / toWidth
                val right = max(left + 1, (x + 1) * width / toWidth)
                var r = 0; var g = 0; var b = 0
                for (sy in top until bottom) for (sx in left until right) {
                    val color = argb[sy * width + sx]
                    r += color shr 16 and 255; g += color shr 8 and 255; b += color and 255
                }
                val count = (bottom - top) * (right - left)
                out[y * toWidth + x] = (255 shl 24) or (r / count shl 16) or (g / count shl 8) or b / count
            }
        }
        return Pixels(toWidth, toHeight, out)
    }

    /** Brightness between pixels, from 0 to 255. Outside the picture, the closest edge answers. */
    fun luma(x: Float, y: Float): Float {
        val cx = x.coerceIn(0f, width - 1f); val cy = y.coerceIn(0f, height - 1f)
        val x0 = cx.toInt(); val y0 = cy.toInt()
        val x1 = min(x0 + 1, width - 1); val y1 = min(y0 + 1, height - 1)
        val fx = cx - x0; val fy = cy - y0
        val top = luma(argb[y0 * width + x0]) * (1 - fx) + luma(argb[y0 * width + x1]) * fx
        val bottom = luma(argb[y1 * width + x0]) * (1 - fx) + luma(argb[y1 * width + x1]) * fx
        return top * (1 - fy) + bottom * fy
    }

    private fun luma(color: Int) = 0.299f * (color shr 16 and 255) + 0.587f * (color shr 8 and 255) + 0.114f * (color and 255)
}
