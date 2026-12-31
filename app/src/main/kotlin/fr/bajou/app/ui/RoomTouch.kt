package fr.bajou.app.ui

import android.content.res.Resources
import android.graphics.Bitmap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import fr.bajou.core.triage.RoomState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** Makes Bajou jump when something is worth it. Does nothing where there is no room. */
val LocalPoke = staticCompositionLocalOf<() -> Unit> { {} }

/** What belongs to the picture of the empty room and still answers a finger. [area] is in pixels of that picture, the same in both lights. */
internal enum class Spot(val area: Rect) {
    Bulbs(Rect(0f, 440f, 1360f, 545f)),
    LittlePlant(Rect(950f, 615f, 1105f, 712f)),
    Lamp(Rect(1075f, 700f, 1280f, 860f)),
    Table(Rect(555f, 1130f, 680f, 1290f)),
    Armchair(Rect(680f, 1030f, 1130f, 1480f)),
    Plant(Rect(0f, 890f, 260f, 1410f)),
    Window(Rect(130f, 560f, 692f, 1175f)),
}

/** How long anything keeps moving after a touch. */
internal const val TOUCHED_SECONDS = 3.5f

/** What is under the finger at [at], in pixels of the room's picture: Bajou's art, a layer or a [Spot]. The nearest to the person comes first. A frame is small: a finger beside it finds it too. */
internal fun RoomArt.touched(at: Offset, state: RoomState, frames: Int, picture: (Int) -> Bitmap): Any? {
    if (onBajou(at, state, picture)) return bajou(state.cheeks)
    val layers = this.photos.take(state.arrivals).asReversed() + boxes.take(state.boxes).asReversed() + this.frames.take(frames).map { it.layer } + books.take(state.books).asReversed()
    return layers.firstOrNull { at.x >= (curtainOver(it)?.right ?: 0f) && solid(picture(it.picture), at.x - it.x, at.y - it.y) }
        ?: this.frames.take(frames).map { it.layer to it.reach }.firstOrNull { (layer, reach) -> at.x >= (curtainOver(layer)?.right ?: 0f) && at in reach }?.first
        ?: Spot.entries.firstOrNull { (it != Spot.Bulbs || lights != null) && at in it.area }
}

internal fun RoomArt.onBajou(at: Offset, state: RoomState, picture: (Int) -> Bitmap): Boolean =
    bajou(state.cheeks).let { solid(picture(it.rest), at.x - it.x, at.y - it.y) }

/**
 * Follows a finger that slides [on] something, even when it came from beside it. From then on the page does not scroll until the finger lifts.
 * A finger that does not move is left to taps, and a button above the room keeps its touches. [onStroke] gets the finger, its move and the time.
 */
internal suspend fun PointerInputScope.detectStrokes(on: (Offset) -> Boolean, onStroke: (finger: Offset, by: Offset, millis: Long) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    var stroking = false
    while (true) {
        // Before the page, which would take the move for a scroll.
        val finger = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
        if (!finger.pressed) return@awaitEachGesture
        val here = on(finger.position)
        if (here && (finger.position - down.position).getDistance() > viewConfiguration.touchSlop) stroking = true
        if (stroking) {
            if (here && finger.positionChanged()) onStroke(finger.position, finger.positionChange(), finger.uptimeMillis)
            finger.consume()
        } else if (awaitPointerEvent(PointerEventPass.Main).changes.any { it.isConsumed }) return@awaitEachGesture
    }
}

/** What a stroke gives back: a light tick every [step] pixels, and a heart when it is long enough, never too often. */
internal class Strokes(private val step: Float) {
    class Felt(val tick: Boolean, val heart: Boolean)

    private var sinceTick = 0f
    private var sinceHeart = 0f
    private var lastHeart = -HEART_MILLIS

    fun slide(distance: Float, millis: Long): Felt {
        sinceTick += distance
        sinceHeart += distance
        val tick = sinceTick >= step
        if (tick) sinceTick = 0f
        val heart = sinceHeart >= 7 * step && millis - lastHeart >= HEART_MILLIS
        if (heart) { sinceHeart = 0f; lastHeart = millis }
        return Felt(tick, heart)
    }

    private companion object { const val HEART_MILLIS = 650L }
}

/** Whether the picture shows something there, and not only a shadow. */
private fun solid(picture: Bitmap, x: Float, y: Float) =
    x >= 0 && y >= 0 && x < picture.width && y < picture.height && (picture.getPixel(x.toInt(), y.toInt()) ushr 24) > 150

/** Sways slowly and calms down, [since] seconds after the touch. */
internal fun sway(since: Float, speed: Float, calm: Float): Float = if (since !in 0f..TOUCHED_SECONDS) 0f else exp(-calm * since) * sin(speed * since)

/** [sum] as it is while it stays under [most], what one touch gives, then less and less: many quick touches never go wild, and never jump. */
internal fun softly(sum: Float, most: Float): Float = (sum / (1.5f * most)).let { sum / (1 + it * it * it * it).pow(0.25f) }

/** Lifts slowly and settles back without a bounce. */
internal fun jump(since: Float): Float = if (since !in 0f..0.7f) 0f else sin(since / 0.7f * PI.toFloat()).let { it * it }

/** When a jump reaches the thing [away] places further on the shelf, and how much is left of it. */
internal fun wave(since: Float, away: Int): Float = jump(since - 0.08f * abs(away)) / (1 + 0.45f * abs(away))
