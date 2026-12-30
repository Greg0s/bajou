package fr.bajou.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.currentCoroutineContext

private val warm = listOf(Palette.Honey, Palette.Lamp, Palette.Paper)
private val cool = listOf(Color(0xFFB9A8E8), Palette.Rug, Color(0xFF8C93E0))

/** Rare on purpose: the app is there to calm down. An ordinary button, a tick or a sorted photo throws nothing. */
enum class Burst(internal val pieces: Int, internal val seconds: Float, internal val colors: List<Color>) {
    /** When Bajou is petted. */
    Hearts(3, 1.4f, listOf(Color(0xFFFF8FA3), Color(0xFFFFB3A7), Palette.Paper)),

    /** Only for a big success, see [Celebrate]. */
    Party(32, 4.5f, warm + cool),
}

internal enum class Shape { Heart, Paper }

/** One piece, [x] and [y] in dp from where it started. */
internal class Spark(val x: Float, val y: Float, val size: Float, val angle: Float, val flat: Float, val alpha: Float, val color: Color, val shape: Shape)

/** Where the piece number [i] of a [burst] is after [time] seconds, on a screen [width] dp wide. The same [seed] gives the same movement. */
internal fun spark(burst: Burst, seed: Int, i: Int, time: Float, width: Float): Spark {
    val dice = Random(seed * 1_000 + i)
    val color = burst.colors[i % burst.colors.size]
    val progress = (time / burst.seconds).coerceIn(0f, 1f)
    val fade = ((1 - progress) / 0.35f).coerceIn(0f, 1f)
    val spin = dice.nextFloat() * 360
    if (burst == Burst.Party) {
        // Falls from above like leaves: slowly, each at its own pace, swaying a little.
        val late = 1.1f * dice.nextFloat()
        val fallen = (time - late).coerceAtLeast(0f)
        val sway = 16 * sin(fallen * (1.4f + dice.nextFloat()) + spin)
        val x = (dice.nextFloat() - 0.5f) * width * 1.05f + sway
        val y = -1.35f * width + width * (0.3f + 0.14f * dice.nextFloat()) * fallen
        val appears = (fallen / 0.4f).coerceIn(0f, 1f)
        return Spark(x, y, 6 + 4 * dice.nextFloat(), spin + 50 * fallen, cos(fallen * (1.4f + 1.2f * dice.nextFloat()) + spin), 0.9f * min(appears, fade), color, Shape.Paper)
    }
    val out = Motion.Out.transform(progress)
    val x = (i - (burst.pieces - 1) / 2f) * 22 + 6 * sin(time * 4 + spin)
    val size = (9 + 4 * dice.nextFloat()) * min(1f, progress * 8)
    return Spark(x, -60 * (0.7f + 0.3f * dice.nextFloat()) * out, size, 12 * sin(time * 3 + spin), 1f, fade, color, Shape.Heart)
}

/** Lets any part of a page throw sparks over everything, without being cut by its own edges. Without a [SparkLayer], nothing happens. */
@Stable
class Sparks {
    internal class Live(val burst: Burst, val at: Offset, val seed: Int) { var since = 0L }

    internal val live = mutableStateListOf<Live>()
    internal var now by mutableLongStateOf(0L)
    internal var shown = false
    private var count = 0

    /** [at] is measured from the corner of the window. */
    fun burst(burst: Burst, at: Offset) { if (shown && live.size < 8) live += Live(burst, at, count++) }
}

val LocalSparks = staticCompositionLocalOf { Sparks() }

/** Draws the sparks above the pages, and nothing at all between two bursts. It never catches a touch. */
@Composable
internal fun SparkLayer(sparks: Sparks, modifier: Modifier) {
    val flying = sparks.live.isNotEmpty()
    LaunchedEffect(sparks) { sparks.shown = currentCoroutineContext()[MotionDurationScale]?.scaleFactor != 0f }
    LaunchedEffect(sparks, flying) {
        while (sparks.live.isNotEmpty()) withFrameNanos { now ->
            sparks.live.forEach { if (it.since == 0L) it.since = now }
            sparks.live.removeAll { now - it.since > it.burst.seconds * 1e9f }
            sparks.now = now
        }
    }
    if (flying) Canvas(modifier) {
        for (live in sparks.live) {
            val time = if (live.since == 0L) 0f else ((sparks.now - live.since) / 1e9f).coerceAtLeast(0f)
            for (i in 0 until live.burst.pieces) draw(live.at, spark(live.burst, live.seed, i, time, size.width / density))
        }
    }
}

private fun DrawScope.draw(at: Offset, spark: Spark) {
    if (abs(spark.flat) < 0.02f) return
    val dp = density
    withTransform({
        translate(at.x + spark.x * dp, at.y + spark.y * dp)
        rotate(spark.angle, Offset.Zero)
        scale(spark.size * dp * spark.flat, spark.size * dp, Offset.Zero)
    }) {
        drawPath(when (spark.shape) { Shape.Heart -> heart; Shape.Paper -> paper }, spark.color, spark.alpha)
    }
}

// Both about two units wide, around zero.
private val paper = Path().apply { addRoundRect(RoundRect(-0.55f, -0.8f, 0.55f, 0.8f, 0.2f, 0.2f)) }
private val heart = Path().apply {
    moveTo(0f, 0.9f)
    cubicTo(-1.5f, -0.2f, -0.8f, -1.2f, 0f, -0.45f)
    cubicTo(0.8f, -1.2f, 1.5f, -0.2f, 0f, 0.9f)
    close()
}
