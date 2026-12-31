package fr.bajou.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.toSize
import fr.bajou.core.media.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What a tap on the zoom goes through. Fingers can stop anywhere up to [MAX_ZOOM]. */
private val ZOOMS = listOf(1f, 3f, 6f, 12f)
private const val MAX_ZOOM = 20f

/**
 * The part of a picture on screen. [x] and [y] go from 0 to 1, from one end of the picture to the other.
 * At a [zoom] of 1 the picture fills the frame.
 */
internal data class Zone(val zoom: Float = 3f, val x: Float = 0.5f, val y: Float = 0.5f) {
    /**
     * After a gesture whose fingers are at [center] and moved by [drag], both as shares of the frame.
     * [shown] is the share of the picture in the frame without zoom. What is under the fingers follows them.
     */
    fun moved(center: Offset, drag: Offset, scale: Float, shown: Size): Zone {
        val next = (zoom * scale).coerceIn(1f, MAX_ZOOM)
        fun along(at: Float, center: Float, drag: Float, shown: Float): Float {
            val before = shown / zoom
            val after = shown / next
            if (after >= 1f) return 0.5f
            return (((1 - before) * at + center * (before - after) - drag * after) / (1 - after)).coerceIn(0f, 1f)
        }
        return Zone(next, along(x, center.x, drag.x, shown.width), along(y, center.y, drag.y, shown.height))
    }

    /** The next step, around the middle of what is shown. */
    fun closer(shown: Size): Zone = moved(Offset(0.5f, 0.5f), Offset.Zero, (ZOOMS.firstOrNull { it > zoom + 0.01f } ?: ZOOMS.first()) / zoom, shown)
}

/** How closely one picture is looked at. Fingers move it at once, a double tap takes it there gently. */
@Stable
internal class ZoomState(private val scope: CoroutineScope) {
    var zone by mutableStateOf(Zone(1f))
        private set
    val zoomed get() = zone.zoom > 1.01f
    private var moving: Job? = null

    fun move(to: Zone) { moving?.cancel(); zone = to }

    fun glide(to: Zone) {
        moving?.cancel()
        val from = zone
        moving = scope.launch {
            animate(0f, 1f, animationSpec = Motion.out(280)) { way, _ ->
                fun between(a: Float, b: Float) = a + (b - a) * way
                zone = Zone(between(from.zoom, to.zoom), between(from.x, to.x), between(from.y, to.y))
            }
        }
    }
}

@Composable
internal fun rememberZoom(): ZoomState { val scope = rememberCoroutineScope(); return remember { ZoomState(scope) } }

/** The share of a picture of this [ratio] that fills the frame, when the whole picture fits in it. Over 1, there is a margin. */
internal fun fitted(frame: Size, ratio: Float): Size {
    val own = frame.width / frame.height
    return if (ratio > own) Size(1f, ratio / own) else Size(own / ratio, 1f)
}

/** A whole photo. Two fingers or a double tap look closer, then one finger moves it. Untouched, it leaves every other gesture to what is around it. */
@Composable
internal fun ZoomablePicture(item: MediaItem, picture: Bitmap?, state: ZoomState, modifier: Modifier) {
    val images = LocalMediaImages.current
    val zoomed = state.zoomed
    // Read only on demand, and dropped after: a whole photo takes tens of megabytes.
    val sharp by produceState<Bitmap?>(null, item.id, item.sizeBytes, zoomed) { value = if (zoomed) images.sharpest(item) else null }
    val shown = sharp ?: picture
    val ratio = if (shown == null) 1f else shown.width.toFloat() / shown.height
    Box(modifier.clipToBounds().zoomable(state, ratio)) {
        if (shown != null) Image(
            shown.asImageBitmap(), null,
            Modifier.fillMaxSize().graphicsLayer {
                val zone = state.zone
                val fitted = fitted(size, ratio)
                scaleX = zone.zoom
                scaleY = zone.zoom
                translationX = (size.width / fitted.width * zone.zoom - size.width).coerceAtLeast(0f) * (0.5f - zone.x)
                translationY = (size.height / fitted.height * zone.zoom - size.height).coerceAtLeast(0f) * (0.5f - zone.y)
            },
            contentScale = ContentScale.Fit,
        )
    }
}

private fun Modifier.zoomable(state: ZoomState, ratio: Float) = pointerInput(state, ratio) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var way = Offset.Zero
        var started = false
        do {
            val event = awaitPointerEvent()
            val fingers = event.changes.count { it.pressed }
            val pan = event.calculatePan()
            way += pan
            // One finger only moves a picture already closer, and not for the slight slip of a tap.
            if (fingers >= 2 || state.zoomed && way.getDistance() > viewConfiguration.touchSlop) started = true
            if (started && fingers > 0 && (fingers >= 2 || state.zoomed)) {
                val center = event.calculateCentroid(useCurrent = false)
                if (center != Offset.Unspecified) state.move(
                    state.zone.moved(Offset(center.x / size.width, center.y / size.height), Offset(pan.x / size.width, pan.y / size.height), event.calculateZoom(), fitted(size.toSize(), ratio)),
                )
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}.pointerInput(state, ratio) {
    detectTapGestures(onDoubleTap = { at ->
        state.glide(if (state.zoomed) Zone(1f) else state.zone.moved(Offset(at.x / size.width, at.y / size.height), Offset.Zero, 3f, fitted(size.toSize(), ratio)))
    })
}
