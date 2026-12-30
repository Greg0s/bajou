package fr.bajou.app.ui

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Matrix
import android.graphics.Paint
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.Cheeks
import fr.bajou.core.triage.RoomState
import kotlin.math.ceil
import kotlin.math.max

/** One movable thing with its shadow, and the corner where it goes in the empty room. */
internal class Layer(@DrawableRes val picture: Int, val x: Float, val y: Float)

/** [corners] of the photo inside the frame, clockwise from the top left. */
internal class FrameLayer(val layer: Layer, val corners: FloatArray)

/** The empty room in one light, and everything that can appear in it, in order of appearance. */
internal class RoomArt(
    @DrawableRes val room: Int, val width: Float, val height: Float,
    val books: List<Layer>, val boxes: List<Layer>, val photos: List<Layer>, val frames: List<FrameLayer>, val bajou: Map<Cheeks, Layer>,
)

/** How many rooms are on screen. The icons of the system bars follow it, so no screen has to declare its own. */
val LocalRoomsOnScreen = staticCompositionLocalOf { mutableIntStateOf(0) }

@Composable
private fun CountRoom() {
    val rooms = LocalRoomsOnScreen.current
    DisposableEffect(rooms) {
        rooms.intValue++
        onDispose { rooms.intValue-- }
    }
}

/**
 * The room fills the screen and shows [state]. A change is animated piece by piece: a book slides onto the shelf, a box goes.
 * It repeats what the text says, so screen readers skip it.
 */
@Composable
fun RoomBackground(state: RoomState, wall: List<MediaItem>, content: @Composable BoxScope.(HazeState) -> Unit) =
    Box(Modifier.fillMaxSize().background(Palette.Wall)) {
        CountRoom()
        val haze = rememberHazeState()
        val light by animateFloatAsState(if (state.lit) 1f else 0f, tween(900), label = "light")
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            // Both lights are drawn only while one fades into the other.
            if (light < 1f) RoomPicture(dayRoom, state, wall, Modifier.fillMaxSize())
            if (light > 0f) RoomPicture(eveningRoom, state, wall, Modifier.fillMaxSize().graphicsLayer { alpha = light })
        }
        // Keeps the title readable, whatever part of the wall is behind it.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x8C231C47), 0.3f to Color.Transparent)))
        CompositionLocalProvider(LocalContentColor provides Color.White) { content(haze) }
    }

@Composable
private fun RoomPicture(art: RoomArt, state: RoomState, wall: List<MediaItem>, modifier: Modifier) {
    val room = ImageBitmap.imageResource(art.room)
    val books = appearing(art.books, state.books)
    val boxes = appearing(art.boxes, state.boxes)
    val floor = appearing(art.photos, state.arrivals)
    val frames = wall.take(art.frames.size).mapIndexed { i, item -> art.frames[i] to key(i) { rememberPicture(item, 512) } }
    val framePictures = frames.map { (frame, _) -> ImageBitmap.imageResource(frame.layer.picture) }
    val cheeks = art.bajou[state.cheeks] ?: art.bajou.values.first()
    val bajou = ImageBitmap.imageResource(cheeks.picture)
    Canvas(modifier) {
        val scale = max(size.width / art.width, size.height / art.height)
        withTransform({
            translate((size.width - art.width * scale) / 2, 0f)
            scale(scale, scale, Offset.Zero)
        }) {
            drawImage(room)
            books.draw(this, drop = art.height * 0.012f)
            frames.forEachIndexed { i, (frame, photo) ->
                // On their own layer, so that the photo stays inside what is visible of its frame: a curtain can hide a part.
                drawContext.canvas.nativeCanvas.saveLayer(null, null)
                drawImage(framePictures[i], Offset(frame.layer.x, frame.layer.y))
                photo?.let { hang(it, frame.corners) }
                drawContext.canvas.nativeCanvas.restore()
            }
            boxes.draw(this, drop = art.height * 0.02f)
            floor.draw(this, drop = art.height * 0.02f)
            drawImage(bajou, Offset(cheeks.x, cheeks.y))
        }
    }
}

/** The pieces shown out of [layers], up to an animated count. */
private class Appearing(val pictures: List<ImageBitmap>, val layers: List<Layer>, val count: () -> Float) {
    fun draw(scope: DrawScope, drop: Float) = pictures.forEachIndexed { i, picture ->
        val shown = (count() - i).coerceIn(0f, 1f)
        if (shown > 0f) scope.drawImage(picture, Offset(layers[i].x, layers[i].y - drop * (1 - shown)), alpha = shown)
    }
}

@Composable
private fun appearing(layers: List<Layer>, count: Int): Appearing {
    val target = count.coerceAtMost(layers.size)
    val animated = animateFloatAsState(target.toFloat(), tween(700), label = "pieces")
    // Pieces on their way out stay until the animation ends.
    val needed = max(target, ceil(animated.value).toInt()).coerceIn(0, layers.size)
    return Appearing(List(needed) { key(it) { ImageBitmap.imageResource(layers[it].picture) } }, layers) { animated.value }
}

/** The frame holds white paper lit like the rest of the room: multiplying gives the photo the same light. */
private fun DrawScope.hang(photo: Bitmap, corners: FloatArray) {
    val frameRatio = (corners[2] - corners[0]) / (corners[7] - corners[1])
    val width = minOf(photo.width.toFloat(), photo.height * frameRatio)
    val height = width / frameRatio
    val left = (photo.width - width) / 2
    val top = (photo.height - height) / 2
    val source = floatArrayOf(left, top, left + width, top, left + width, top + height, left, top + height)
    val matrix = Matrix().apply { setPolyToPoly(source, 0, corners, 0, 4) }
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    paint.blendMode = BlendMode.MODULATE
    val canvas = drawContext.canvas.nativeCanvas
    canvas.save()
    canvas.concat(matrix)
    canvas.clipRect(left, top, left + width, top + height)
    canvas.drawBitmap(photo, 0f, 0f, paint)
    canvas.restore()
}

/** The room out of focus, behind a photo to look at. */
@Composable
fun BlurredRoom(content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize().background(Palette.Ink)) {
    CountRoom()
    Image(painterResource(R.drawable.room_blurred), null, Modifier.fillMaxSize().blur(22.dp), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Color(0x8C231C47)))
    CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
}

@Composable
fun Modifier.glass(glass: Glass, shape: Shape, behind: HazeState): Modifier = clip(shape)
    .hazeBlur(
        input = HazeInput.Sources(behind),
        style = HazeBlurStyle {
            blurRadius(26.dp)
            noiseFactor(0f)
            backgroundColor(Palette.Wall)
            colorEffects(listOf(HazeColorEffect.tint(glass.pane)))
        },
    )
    .border(1.dp, glass.edge, shape)
