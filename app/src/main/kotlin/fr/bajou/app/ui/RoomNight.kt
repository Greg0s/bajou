package fr.bajou.app.ui

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.ui.geometry.Offset
import kotlin.math.sin

/** Night over the room. Bajou [sleeps], or stays awake. What the room holds never changes with the hour. */
class Night(val sleeps: Boolean)

/** Turns either light of the room into a night, with the same pictures: whatever the room shows stays where it was. */
internal class NightLight(private val art: RoomArt) {
    private val window = art.outside.window
    private val moon = Offset(window.left + window.width * 0.27f, window.top + window.height * 0.2f)
    private val dark = Paint().apply {
        blendMode = BlendMode.MULTIPLY
        val lamp = art.lights?.lamp
        // The lamp keeps its corner warm. Without it, the moon comes in through the window.
        shader = if (lamp != null) RadialGradient(
            lamp.x, lamp.y + 130, 1_150f, intArrayOf(0xFFFFF0DC.toInt(), 0xFFE3C2B4.toInt(), 0xFF8A7FAE.toInt(), 0xFF4A4C8C.toInt()), floatArrayOf(0f, 0.2f, 0.55f, 1f), Shader.TileMode.CLAMP,
        ) else RadialGradient(
            window.center.x + 190, window.bottom + 130, 1_250f, intArrayOf(0xFF9AA6E6.toInt(), 0xFF7480C4.toInt(), 0xFF454B8A.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
    }
    private val sky = Paint().apply {
        shader = LinearGradient(0f, window.top, 0f, window.bottom, 0xFF232A78.toInt(), 0xFF6672CC.toInt(), Shader.TileMode.CLAMP)
    }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF6DC.toInt() }

    private val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF6DC.toInt(); typeface = android.graphics.Typeface.DEFAULT_BOLD }

    /** Instead of the sky of the day, behind the hills. */
    fun sky(canvas: Canvas, time: Float, falls: Float) {
        sky.alpha = (falls * 255).toInt()
        canvas.drawRect(window.left - 40, window.top - 40, window.right + 40, window.bottom + 40, sky)
        for (i in 0 until STARS) {
            val x = window.left + window.width * ((i * 0.618f + 0.07f) % 1f)
            val y = window.top + window.height * (0.04f + 0.5f * ((i * 0.381f) % 1f))
            white.alpha = (falls * (150 + 105 * sin(time * (0.5f + i % 4 * 0.2f) + i))).toInt().coerceIn(0, 255)
            canvas.drawCircle(x, y, 1.8f + i % 3 * 0.8f, white)
        }
        white.alpha = (falls * 255).toInt()
        canvas.drawCircle(moon.x, moon.y, MOON, white)
    }

    fun darken(canvas: Canvas, falls: Float) {
        dark.alpha = (falls * 255).toInt()
        canvas.drawRect(-200f, -200f, art.width + 200, art.height + MORE_FLOOR + 200, dark)
    }

    /** Three letters rise from Bajou's head, one after the other, slowly. */
    fun dreams(canvas: Canvas, falls: Float, time: Float, x: Float, y: Float) {
        for (i in 0 until 3) {
            val rise = (time / 6f + (i + 0.6f) / 3.4f) % 1f
            letter.alpha = (falls * 200 * sin(rise * Math.PI.toFloat())).toInt().coerceIn(0, 255)
            letter.textSize = 30f + 34 * rise
            canvas.drawText("z", x + 75 * rise + 7 * sin(time * 0.8f + i), y - 120 * rise, letter)
        }
    }

    /** What shines in the dark. */
    fun shine(falls: Float, glow: (x: Float, y: Float, radius: Float, strength: Float) -> Unit) {
        glow(moon.x, moon.y, MOON * 1.5f, 0.8f * falls)
        glow(moon.x, moon.y, MOON * 5, 0.3f * falls)
        val lights = art.lights ?: return
        for (i in lights.bulbs.indices step 2) glow(lights.bulbs[i], lights.bulbs[i + 1], 44f, 0.75f * falls)
        glow(lights.lamp.x, lights.lamp.y, 420f, 0.3f * falls)
    }

    private companion object { const val STARS = 16; const val MOON = 27f }
}
