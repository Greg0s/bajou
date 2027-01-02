package fr.bajou.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalResources
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.RoomState
import kotlin.math.ceil
import kotlin.math.max

/** Everything in the room. Without [life], a still picture. */
@Composable
internal fun RoomScene(art: RoomArt, state: RoomState, wall: List<MediaItem>, frames: FrameChange?, view: RoomView, life: RoomLife?, opening: () -> Float, modifier: Modifier, falls: () -> Float = { 0f }, sleeps: Boolean = false) {
    val resources = LocalResources.current
    val painter = remember(art, resources) { RoomPainter(art, resources) }
    val books = appearing(art.books, state.books)
    val boxes = appearing(art.boxes, state.boxes)
    val floor = appearing(art.photos, state.arrivals)
    val hung = art.frames.mapIndexedNotNull { i, frame ->
        key(i) {
            val item = wall.getOrNull(i)
            val shown = arrival(item)
            val marked = animateFloatAsState(if (frames?.marked == i) 1f else 0f, Motion.out(), label = "marked")
            if (item != null) Hung(frame, rememberPicture(item, 512), marked = marked::value, shown = shown)
            else if (i == wall.size && frames?.empty == true) Hung(frame, null, empty = frames.onTouch != null, marked = marked::value, shown = shown)
            else null
        }
    }
    val bajou = art.bajou(state.cheeks)
    Canvas(modifier) {
        val panelTop = view.panelTop(size.height)
        val framing = frame(art, size.width, size.height, panelTop)
        // The camera moves in as the app opens.
        val zoom = 1.07f - 0.07f * Motion.Out.transform(opening())
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            canvas.save()
            canvas.translate(framing.x, framing.y)
            canvas.scale(framing.scale, framing.scale)
            canvas.scale(zoom, zoom, art.width / 2, art.bottom * 0.7f)
            painter.paint(canvas, life, books, boxes, floor, hung, bajou, falls(), sleeps)
            canvas.restore()
        }
    }
}

/** A photo in its frame, or an [empty] one that waits for a photo and says so. [shown] goes from 0 to 1 as it is hung, [marked] as it is picked out. */
internal class Hung(val frame: FrameLayer, val photo: Bitmap?, val empty: Boolean = false, val marked: () -> Float = { 0f }, val shown: () -> Float)

/** Photos already there when the room opens do not move. */
@Composable
private fun arrival(item: MediaItem?): () -> Float {
    val first = remember { item?.key }
    val shown = remember(item?.key) { Animatable(if (item?.key == first) 1f else 0f) }
    LaunchedEffect(item?.key) { shown.animateTo(1f, spring(0.85f, Spring.StiffnessLow)) }
    return { shown.value }
}

/** The pieces shown out of [layers], up to an animated [count]. */
internal class Appearing(val layers: List<Layer>, val needed: Int, val count: () -> Float)

@Composable
private fun appearing(layers: List<Layer>, count: Int): Appearing {
    val target = count.coerceAtMost(layers.size)
    val animated = animateFloatAsState(target.toFloat(), tween(900), label = "pieces")
    // Pieces on their way out stay until the animation ends.
    val needed = max(target, ceil(animated.value).toInt()).coerceIn(0, layers.size)
    return Appearing(layers, needed) { animated.value }
}
