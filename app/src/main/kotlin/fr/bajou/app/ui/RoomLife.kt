package fr.bajou.app.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext

/**
 * What moves on its own in the room: a clock, and how the phone is held. Only drawing reads it, so nothing is composed again.
 * It stays at zero when the person turned animations off or saves the battery, and in tests: the room is then a still picture.
 */
@Stable
internal class RoomLife {
    /** Seconds since the room showed. */
    var time by mutableFloatStateOf(0f)
        private set

    /** From -1 to 1. */
    var tiltX by mutableFloatStateOf(0f)
        private set
    var tiltY by mutableFloatStateOf(0f)
        private set

    /** When Bajou was last touched. */
    var pokedAt by mutableFloatStateOf(Float.NEGATIVE_INFINITY)
        private set

    private val hold = Hold()
    private var clock = 0f
    private var quietSince = 0f
    private val woken = Channel<Unit>(Channel.CONFLATED)

    /** A phone left on a table must not draw the same room until its screen turns off. */
    val asleep get() = clock - quietSince > QUIET_SECONDS

    fun poke() {
        if (time > 0f) pokedAt = time
        wake()
    }

    fun held(x: Float, y: Float) { if (hold.read(x, y)) wake() }

    private fun wake() {
        quietSince = clock
        woken.trySend(Unit)
    }

    suspend fun sleep() {
        while (asleep) woken.receive()
    }

    /** Called for each frame. Slow movements are drawn 30 times per second, which spares the battery; the relief follows the hand at full speed. */
    fun advance(seconds: Float) {
        clock += seconds
        hold.advance(seconds)
        // Without any movement of the hand, a slow sway keeps showing that the room has depth.
        val x = (hold.x + 0.22f * sin(clock * 0.45f)).coerceIn(-1f, 1f)
        val y = (hold.y + 0.15f * sin(clock * 0.31f + 1)).coerceIn(-1f, 1f)
        if (clock - time < 0.030f && abs(x - tiltX) + abs(y - tiltY) < 0.004f) return
        time = clock
        tiltX = x
        tiltY = y
    }

    internal companion object { const val QUIET_SECONDS = 30f }
}

/** Turns gravity into a tilt. However the phone is held, that position soon becomes the straight one. */
internal class Hold {
    var x = 0f
        private set
    var y = 0f
        private set
    private var now: Pair<Float, Float>? = null
    private var restX = 0f
    private var restY = 0f

    private var lastX = 0f
    private var lastY = 0f

    /** [gravityX] and [gravityY] in m/s², as Android gives them. Returns whether the phone really moved: a still one trembles a little. */
    fun read(gravityX: Float, gravityY: Float): Boolean {
        if (now == null) { restX = gravityX; restY = gravityY }
        now = gravityX to gravityY
        if (abs(gravityX - lastX) + abs(gravityY - lastY) < 0.25f) return false
        lastX = gravityX
        lastY = gravityY
        return true
    }

    fun advance(seconds: Float) {
        val (gx, gy) = now ?: return
        val slow = 1 - exp(-seconds / 2.5f)
        restX += (gx - restX) * slow
        restY += (gy - restY) * slow
        val quick = 1 - exp(-seconds / 0.12f)
        x += (((gx - restX) / FULL_TILT).coerceIn(-1f, 1f) - x) * quick
        y += (((gy - restY) / FULL_TILT).coerceIn(-1f, 1f) - y) * quick
    }

    private companion object { const val FULL_TILT = 3f }
}

@Composable
internal fun rememberRoomLife(): RoomLife {
    val life = remember { RoomLife() }
    val context = LocalContext.current
    LifecycleResumeEffect(life) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) = life.held(event.values[0], event.values[1])
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (gravity != null) sensors.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_GAME)
        onPauseOrDispose { sensors.unregisterListener(listener) }
    }
    LaunchedEffect(life) {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isPowerSaveMode || currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        var before = 0L
        while (true) {
            if (life.asleep) { life.sleep(); before = 0L }
            withInfiniteAnimationFrameNanos { now ->
                // After a pause, the room goes on from where it was.
                if (before != 0L) life.advance(((now - before) / 1e9f).coerceIn(0f, 0.1f))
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
    val wobble = if (poked) exp(-3.2f * sincePoke) * sin(15f * sincePoke) else 0f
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
