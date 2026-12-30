package fr.bajou.app.ui

import android.content.Context
import android.os.PowerManager
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext

/**
 * What moves on its own in the room: a clock. Only drawing reads it, so nothing is composed again.
 * It stays at zero when the person turned animations off or saves the battery, and in tests: the room is then a still picture.
 */
@Stable
internal class RoomLife {
    /** Seconds since the room showed. */
    var time by mutableFloatStateOf(0f)
        private set

    /** When Bajou was last touched. */
    var pokedAt by mutableFloatStateOf(Float.NEGATIVE_INFINITY)
        private set

    /** What was touched, and when. */
    private val touches = HashMap<Any, Float>()
    private var lastTouch = Float.NEGATIVE_INFINITY

    /** Where the last touch was, across the room. */
    var touchX = 0f
        private set

    private var clock = 0f
    private var quiet = 0f
    private val woken = Channel<Unit>(Channel.CONFLATED)

    /** A phone left on a table must not draw the same room until its screen turns off. */
    val asleep get() = quiet > QUIET_SECONDS

    fun poke() {
        if (time > 0f) { pokedAt = time; lastTouch = clock }
        wake()
    }

    fun touch(target: Any, x: Float) {
        wake()
        if (time <= 0f) return
        touches[target] = clock
        lastTouch = clock
        touchX = x
    }

    /** Seconds since [target] was touched, or a negative number. */
    fun since(target: Any): Float = touches[target]?.let { time - it }?.takeIf { it <= TOUCHED_SECONDS } ?: -1f

    /** Any touch on the screen. */
    fun wake() {
        quiet = 0f
        woken.trySend(Unit)
    }

    suspend fun sleep() {
        while (asleep) woken.receive()
    }

    /** Called for each frame. What moves on its own is slow, and drawing it 30 times per second spares the battery. An answer to a touch gets every frame. */
    fun advance(seconds: Float) {
        // Things move at most this far in one frame. After a pause, the room goes on from where it was.
        val step = seconds.coerceIn(0f, 0.1f)
        clock += step
        // Resting counts real seconds, or a phone that draws slowly would go on for longer.
        quiet += if (seconds > PAUSE_SECONDS) step else seconds
        if (clock - time >= 0.030f || clock - lastTouch < TOUCHED_SECONDS) time = clock
    }

    internal companion object {
        const val QUIET_SECONDS = 30f

        /** No frame is this long: the app was in the background. */
        const val PAUSE_SECONDS = 2f
    }
}

@Composable
internal fun rememberRoomLife(): RoomLife {
    val life = remember { RoomLife() }
    val context = LocalContext.current
    LaunchedEffect(life) {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isPowerSaveMode || currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        var before = 0L
        while (true) {
            if (life.asleep) { life.sleep(); before = 0L }
            withInfiniteAnimationFrameNanos { now ->
                if (before != 0L) life.advance((now - before) / 1e9f)
                before = now
            }
        }
    }
    return life
}

/** Bajou's face and body at one moment. */
internal data class Pose(
    val face: Face,
    /** -1 breathed out, 1 breathed in. */
    val breath: Float,
    /** Where the head turns, from -1 to 1. */
    val turn: Float,
    val nod: Float,
    val leftEar: Float,
    val rightEar: Float,
    /** Above 0 pressed down, below 0 stretched. */
    val squash: Float,
)

internal enum class Face { Rest, Blink, Joy }

/** A still Bajou, for when nothing moves. */
internal fun stillPose(smiling: Boolean) = Pose(if (smiling) Face.Joy else Face.Rest, 0f, 0f, 0f, 0f, 0f, 0f)

/** [smiling] is the Bajou whose work is over: eyes closed with a smile, opened from time to time. */
internal fun pose(time: Float, sincePoke: Float, smiling: Boolean): Pose {
    if (time <= 0f) return stillPose(smiling)
    val poked = sincePoke in 0f..POKED_SECONDS
    val face = when {
        poked && sincePoke > 0.05f -> Face.Joy
        smiling && !awake(time) -> Face.Joy
        blinks(time) -> Face.Blink
        else -> Face.Rest
    }
    val wobble = if (poked) 0.8f * exp(-2.8f * sincePoke) * sin(9f * sincePoke) else 0f
    return Pose(
        face, breath = sin(time * 2 * PI.toFloat() / 3.8f), turn = glance(time, 3.7f, 0f), nod = glance(time, 5.3f, 40f) * 0.5f,
        leftEar = flick(time, 6.1f, 1f) + wobble, rightEar = flick(time, 7.9f, 9f) - wobble, squash = wobble * 0.09f,
    )
}

internal const val POKED_SECONDS = 1.8f

/** The same number from 0 to 1 for the same step: the life of the room can be tested. */
private fun chance(step: Float, seed: Float): Float = (sin(step * 12.9898f + seed * 78.233f) * 43758.547f).let { it - floor(it) }

/** One blink every 3.4 seconds at an uneven moment, and sometimes two. */
internal fun blinks(time: Float): Boolean {
    val step = floor(time / 3.4f)
    val at = time - step * 3.4f - 0.4f - chance(step, 1f) * 2.2f
    return at in 0f..0.13f || (chance(step, 2f) > 0.7f && at in 0.27f..0.39f)
}

private fun awake(time: Float) = time % 11f in 6f..9.5f

/** Goes from one direction to another every [every] seconds, and stays there in between. */
private fun glance(time: Float, every: Float, seed: Float): Float {
    val step = floor(time / every)
    fun aim(step: Float) = if (step < 0) 0f else chance(step, seed) * 2 - 1
    val moving = ((time - step * every) / 0.7f).coerceIn(0f, 1f)
    val eased = moving * moving * (3 - 2 * moving)
    return aim(step - 1) + (aim(step) - aim(step - 1)) * eased
}

/** An ear shakes once in a while. */
private fun flick(time: Float, every: Float, seed: Float): Float {
    val step = floor(time / every)
    val at = time - step * every - 1 - chance(step, seed) * (every - 2.5f)
    return if (at in 0f..1f) exp(-6 * at) * sin(26 * at) else 0f
}
