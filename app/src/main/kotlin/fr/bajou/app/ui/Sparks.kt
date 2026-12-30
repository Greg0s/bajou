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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.currentCoroutineContext

private val warm = listOf(Palette.Honey, Palette.Lamp, Palette.Paper)
private val cool = listOf(Color(0xFFB9A8E8), Palette.Rug, Color(0xFF8C93E0))

/** The small rewards. Keeping and discarding get as many: the app never pushes to discard. */
enum class Burst(internal val pieces: Int, internal val reach: Float, internal val seconds: Float, internal val colors: List<Color>) {
    /** Under the finger. */
    Touch(8, 38f, 0.5f, warm),
    Keep(12, 74f, 0.65f, warm),
    Discard(12, 74f, 0.65f, cool),
    Hearts(6, 78f, 1.1f, listOf(Color(0xFFFF8FA3), Color(0xFFFFB3A7), Palette.Paper)),

    /** Once a whole task is over, never for a single file. */
    Party(70, 0f, 2.4f, warm + cool + Color(0xFFFF8FA3)),
}

internal enum class Shape { Dot, Star, Heart, Paper }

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
        // Thrown from both sides towards the middle, then falling slowly like paper.
        val side = if (i % 2 == 0) 1 else -1
        val speed = width * (0.5f + 1.3f * dice.nextFloat())
        val drag = 1 - exp(-2.6f * time)
        val flutter = 10 * sin(time * (4 + 3 * dice.nextFloat()) + spin)
        val x = -side * width / 2 + side * speed * 0.55f * drag / 1.5f + flutter
        val y = -(0.5f + 0.9f * dice.nextFloat()) * width * drag * 0.9f + 95 * time * time
        return Spark(x, y, 7 + 5 * dice.nextFloat(), spin + 200 * time, cos(time * (5 + 5 * dice.nextFloat()) + spin), fade, color, if (i % 5 == 0) Shape.Star else Shape.Paper)
    }
    val out = Motion.Out.transform(progress)
    val near = 0.55f + 0.45f * dice.nextFloat()
    if (burst == Burst.Hearts) {
        val x = (i - (burst.pieces - 1) / 2f) * 15 + 7 * sin(time * 5 + spin)
        return Spark(x, -burst.reach * near * out, (9 + 5 * dice.nextFloat()) * min(1f, progress * 8), 14 * sin(time * 4 + spin), 1f, fade, color, Shape.Heart)
    }
    val direction = (i + 0.6f * dice.nextFloat()) / burst.pieces * 2 * PI.toFloat()
    val shape = if (i % 2 == 0) Shape.Star else Shape.Dot
    // Already around the button on the first frame, not hidden by it.
    val away = burst.reach * near * (0.4f + 0.6f * out)
    val size = (if (shape == Shape.Star) 7f else 2.6f) * (0.8f + 0.5f * dice.nextFloat()) * (1 - 0.7f * progress)
    return Spark(cos(direction) * away, sin(direction) * away + 14 * progress * progress, size, spin + 90 * progress, 1f, fade, color, shape)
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
        drawPath(when (spark.shape) { Shape.Dot -> dot; Shape.Star -> star; Shape.Heart -> heart; Shape.Paper -> paper }, spark.color, spark.alpha)
    }
}

// All of them about two units wide, around zero.
private val dot = Path().apply { addOval(Rect(-1f, -1f, 1f, 1f)) }
private val paper = Path().apply { addRoundRect(RoundRect(-0.55f, -0.8f, 0.55f, 0.8f, 0.2f, 0.2f)) }
private val star = Path().apply {
    moveTo(0f, -1f)
    quadraticTo(0.16f, -0.16f, 1f, 0f)
    quadraticTo(0.16f, 0.16f, 0f, 1f)
    quadraticTo(-0.16f, 0.16f, -1f, 0f)
    quadraticTo(-0.16f, -0.16f, 0f, -1f)
    close()
}
private val heart = Path().apply {
    moveTo(0f, 0.9f)
    cubicTo(-1.5f, -0.2f, -0.8f, -1.2f, 0f, -0.45f)
    cubicTo(0.8f, -1.2f, 1.5f, -0.2f, 0f, 0.9f)
    close()
}

/** Remembers where something is, to throw sparks from its middle. */
@Stable
class SparkPoint {
    internal var placed: LayoutCoordinates? = null
    val middle: Offset? get() = placed?.takeIf { it.isAttached }?.let { it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) }
}

fun Modifier.sparksFrom(point: SparkPoint) = onPlaced { point.placed = it }

fun Sparks.burst(burst: Burst, from: SparkPoint) { from.middle?.let { burst(burst, it) } }
