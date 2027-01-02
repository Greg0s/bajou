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
import androidx.compose.ui.geometry.Offset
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

    /** What was touched, when and where across the room. A new touch adds to the ones before it: nothing starts again from zero. */
    private class Touch(val target: Any, val at: Float, val x: Float)

    private val touches = ArrayList<Touch>()
    private var lastTouch = Float.NEGATIVE_INFINITY

    val petting = Petting()

    private var clock = 0f
    private var quiet = 0f
    private val woken = Channel<Unit>(Channel.CONFLATED)

    /** A phone left on a table must not draw the same room until its screen turns off. */
    val asleep get() = quiet > QUIET_SECONDS

    fun poke() {
        touch(Poke, 0f)
    }

    fun touch(target: Any, x: Float) {
        wake()
        if (time <= 0f) return
        touches += Touch(target, clock, x)
        lastTouch = clock
    }

    /** A finger slides on Bajou: it is at [at] and moved by [by], in pixels of the room. */
    fun pet(at: Offset, by: Offset) {
        wake()
        if (time <= 0f) return
        petting.slide(at, by)
        lastTouch = clock
    }

    /** Whether [target] still answers a touch. */
    fun touching(target: Any) = touches.any { it.target === target }

    /** Seconds since each touch of [target], the oldest first. */
    fun eachTouch(target: Any, use: (since: Float) -> Unit) { for (touch in touches) if (touch.target === target) use(time - touch.at) }

    /** What all the touches of [target] do together. */
    fun sumOf(target: Any, answer: (since: Float, x: Float) -> Float): Float {
        var sum = 0f
        for (touch in touches) if (touch.target === target) sum += answer(time - touch.at, touch.x)
        return sum
    }

    /** The same, never much more than [most], what one touch does. */
    inline fun felt(target: Any, most: Float, crossinline answer: (since: Float) -> Float): Float = softly(sumOf(target) { since, _ -> answer(since) }, most)

    /** Seconds since each time Bajou was touched. */
    fun pokes(): List<Float> = buildList { eachTouch(Poke) { add(it) } }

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
        petting.advance(step)
        // Resting counts real seconds, or a phone that draws slowly would go on for longer.
        quiet += if (seconds > PAUSE_SECONDS) step else seconds
        touches.removeAll { clock - it.at > TOUCHED_SECONDS }
        if (clock - time >= 0.030f || clock - lastTouch < TOUCHED_SECONDS) time = clock
    }

    internal companion object {
        const val QUIET_SECONDS = 30f

        /** No frame is this long: the app was in the background. */
        const val PAUSE_SECONDS = 2f

        private object Poke
    }
}

/** How Bajou feels a hand that strokes it. Everything follows the finger softly and fades once it leaves. */
internal class Petting {
    /** From 0, no hand, to 1, a hand that has been there for a moment. */
    var level = 0f
        private set

    /** Where the hand is, a little late. */
    var at = Offset.Zero
        private set

    /** How far the fur is pulled under the hand. */
    var pull = Offset.Zero
        private set

    private var finger = Offset.Zero
    private var still = Float.POSITIVE_INFINITY

    fun slide(to: Offset, by: Offset) {
        if (level < 0.01f) at = to
        finger = to
        still = 0f
        pull = (pull + by * 0.4f).let { if (it.getDistance() > PULL) it * (PULL / it.getDistance()) else it }
    }

    fun advance(seconds: Float) {
        still += seconds
        // A hand that rests for a moment is still a hand. Bajou takes its time to come back.
        val here = still < 0.4f
        level += ((if (here) 1f else 0f) - level) * (1 - exp(-seconds * if (here) 5f else 1.6f))
        if (!here && level < 0.01f) level = 0f
        at += (finger - at) * (1 - exp(-seconds * 12))
        pull *= exp(-seconds * 6)
    }

    private companion object { const val PULL = 22f }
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

/**
 * [smiling] is the Bajou whose work is over: eyes closed with a smile, opened from time to time.
 * [pokes] are the seconds since each touch: they add up. Bajou closes its eyes under a hand, [petted] from 0 to 1, and leans its head towards it: [lean] goes from -1 to 1 both ways.
 */
internal fun pose(time: Float, pokes: List<Float>, smiling: Boolean, petted: Float = 0f, lean: Offset = Offset.Zero, sleeps: Boolean = false): Pose {
    if (time <= 0f) return if (sleeps) stillPose(smiling).copy(face = Face.Blink, nod = 1f) else stillPose(smiling)
    val poked = pokes.any { it > 0.05f && it <= POKED_SECONDS }
    val face = when {
        poked || petted > 0.25f -> Face.Joy
        sleeps -> Face.Blink
        smiling && !awake(time) -> Face.Joy
        blinks(time) -> Face.Blink
        else -> Face.Rest
    }
    // Asleep, only its breath and its ears move.
    val looks = if (sleeps) 0f else 1f
    val wobble = softly(pokes.fold(0f) { sum, since -> sum + if (since in 0f..TOUCHED_SECONDS) 0.8f * exp(-2.8f * since) * sin(9f * since) else 0f }, 0.6f)
    return Pose(
        face, breath = sin(time * 2 * PI.toFloat() / if (sleeps) 5.6f else 3.8f) * if (sleeps) 1.5f else 1f, 
        turn = (looks * glance(time, 3.7f, 0f)).towards(1.5f * lean.x, petted), nod = (looks * glance(time, 5.3f, 40f) * 0.5f + 1 - looks).towards(1.2f * lean.y, petted),
        leftEar = flick(time, 6.1f, 1f) + wobble, rightEar = flick(time, 7.9f, 9f) - wobble, squash = wobble * 0.09f,
    )
}

private fun Float.towards(other: Float, part: Float) = this + (other - this) * part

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
