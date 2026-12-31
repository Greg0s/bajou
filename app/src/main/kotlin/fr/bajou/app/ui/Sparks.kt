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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.imageResource
import fr.bajou.app.R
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
    /** When Bajou is petted. They are pictures, in the same soft matter as the room: see [hearts]. */
    Hearts(3, 2.4f, listOf(Color.Unspecified)),

    /** One small heart, from time to time, while a finger strokes Bajou. */
    Stroke(1, 2.4f, listOf(Color.Unspecified)),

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
    // A large heart, then two small ones on its sides. Each swells, floats up like a bubble, turns a little and melts away.
    val late = 0.16f * i
    val age = (time - late).coerceAtLeast(0f)
    val life = (age / (burst.seconds - late)).coerceIn(0f, 1f)
    val side = if (i == 0) 0f else if ((i + seed) % 2 == 0) 1f else -1f
    val swelling = landing((age / 0.5f).coerceIn(0f, 1f))
    val leaving = ((life - 0.6f) / 0.4f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    val large = burst == Burst.Hearts && i == 0
    val size = (if (large) 15f else 8.5f + 2 * dice.nextFloat()) * (0.3f + 0.7f * swelling) * (1 - 0.15f * leaving)
    val rise = (if (large) 92 else 62 + 8 * i) * (1 - (1 - life) * (1 - life))
    val sway = sin(age * 2.1f + spin)
    val x = side * (17 + 13 * life) + 7 * life * sway
    val appears = (age / 0.2f).coerceIn(0f, 1f)
    return Spark(x, -8 - rise, size, side * 10 + 7 * sway, cos(0.5f * sin(age * 1.7f + spin)), appears * (1 - leaving), color, Shape.Heart)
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
    val hearts = hearts()
    if (flying) Canvas(modifier) {
        for (live in sparks.live) {
            val time = if (live.since == 0L) 0f else ((sparks.now - live.since) / 1e9f).coerceAtLeast(0f)
            for (i in 0 until live.burst.pieces) draw(live.at, spark(live.burst, live.seed, i, time, size.width / density), hearts[(if (live.burst == Burst.Stroke) live.seed else i) % hearts.size])
        }
    }
}

/** Coral and blush. Written by `heartP.py`, kept with the sources of the room. */
@Composable
private fun hearts() = listOf(ImageBitmap.imageResource(R.drawable.heart_coral), ImageBitmap.imageResource(R.drawable.heart_blush))

private fun DrawScope.draw(at: Offset, spark: Spark, heart: ImageBitmap) {
    if (abs(spark.flat) < 0.02f) return
    val dp = density
    withTransform({
        translate(at.x + spark.x * dp, at.y + spark.y * dp)
        rotate(spark.angle, Offset.Zero)
        scale(spark.size * dp * spark.flat, spark.size * dp, Offset.Zero)
    }) {
        when (spark.shape) {
            Shape.Heart -> scale(HEART / heart.width, HEART / heart.height, Offset.Zero) { drawImage(heart, Offset(-heart.width / 2f, -heart.height / 2f), spark.alpha) }
            Shape.Paper -> drawPath(paper, spark.color, spark.alpha)
        }
    }
}

// Both are drawn about two units wide, around zero. A heart's picture is wider: it has some room around the heart.
private const val HEART = 2.5f
private val paper = Path().apply { addRoundRect(RoundRect(-0.55f, -0.8f, 0.55f, 0.8f, 0.2f, 0.2f)) }
