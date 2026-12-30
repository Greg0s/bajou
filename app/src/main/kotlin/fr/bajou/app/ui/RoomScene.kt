package fr.bajou.app.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalResources
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.Cheeks
import fr.bajou.core.triage.RoomState
import java.lang.ref.SoftReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One movable thing with its shadow, and the corner where it goes in the empty room. [relief] is how near it is, see [Relief]. */
internal class Layer(@DrawableRes val picture: Int, val x: Float, val y: Float, val relief: Float)

/** [corners] of the photo inside the frame, clockwise from the top left. */
internal class FrameLayer(val layer: Layer, val corners: FloatArray)

/**
 * How near each point of a picture is, at the corners of a grid: 0 where Bajou sits, -1 on the wall, above 0 in front.
 * Measured on the 3D model, so that tilting the phone moves every point as much as it would for real.
 */
internal class Relief(val columns: Int, val rows: Int, text: String) {
    val near = FloatArray((columns + 1) * (rows + 1)) { (text[it] - '(') / 51f * 3.2f - 1.6f }
}

/** What is behind the hole of the [window]. */
internal class Outside(val sky: Layer, val hills: Layer, val clouds: List<Int>, val window: Rect)

/** What shines in the evening, as x and y pairs for the [bulbs]. Steam rises from the [mug]. */
internal class Lights(val bulbs: FloatArray, val lamp: Offset, val mug: Offset)

internal class BajouArt(
    @DrawableRes val rest: Int, @DrawableRes val blink: Int, @DrawableRes val joy: Int, val x: Float, val y: Float, val near: Float,
    val relief: Relief, val ears: List<Offset>, val smiling: Boolean = false,
)

/** The empty room in one light, and everything that can appear in it, in order of appearance. What matters is between [top] and [bottom]. */
internal class RoomArt(
    @DrawableRes val room: Int, val width: Float, val height: Float, val top: Float, val bottom: Float,
    val relief: Relief, val outside: Outside, val curtains: List<Rect>, val lights: Lights? = null,
    val books: List<Layer>, val boxes: List<Layer>, val photos: List<Layer>, val frames: List<FrameLayer>, val bajou: Map<Cheeks, BajouArt>,
) {
    fun bajou(cheeks: Cheeks) = bajou[cheeks] ?: bajou.values.first()
}

/** The room's pictures, read once for all the screens that show it. */
internal object RoomPictures {
    private val read = ConcurrentHashMap<Int, SoftReference<Bitmap>>()

    fun get(resources: Resources, @DrawableRes id: Int): Bitmap = read[id]?.get() ?: synchronized(this) {
        read[id]?.get() ?: BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })
            .also { read[id] = SoftReference(it) }
    }

    /** Reads the large ones ahead, away from the main thread: the first screen then opens without a hitch. */
    fun prepare(resources: Resources) = thread(name = "room", priority = Thread.NORM_PRIORITY - 1) {
        for (art in listOf(dayRoom, eveningRoom)) {
            val bajou = art.bajou.values.flatMap { listOf(it.rest, it.blink, it.joy) }
            for (id in listOf(art.room, art.outside.sky.picture, art.outside.hills.picture) + art.outside.clouds + bajou) get(resources, id).prepareToDraw()
        }
    }
}

/** Where the room is on screen: [scale] pixels for one pixel of the picture, moved by [x] and [y]. */
internal data class Framing(val scale: Float, val x: Float, val y: Float)

/** The margin of the picture that only shows when the room tilts. */
private const val MARGIN = 30f

/** Shows the whole room above [panelTop]: from wall to wall, moved up when the panel is tall. */
internal fun frame(art: RoomArt, width: Float, height: Float, panelTop: Float): Framing {
    val scale = max(width / (art.width - 2 * MARGIN), height / (art.height - 2 * MARGIN))
    val y = (panelTop - (art.bottom + 12) * scale).coerceIn(max(-art.top * scale, height - (art.height - MARGIN) * scale), 0f)
    return Framing(scale, (width - art.width * scale) / 2, y)
}

/** How low the room goes on screen once moved up as far as [title], the bottom of what is written over it, allows. */
internal fun roomBottom(width: Float, height: Float, title: Float): Float {
    val scale = frame(dayRoom, width, height, height).scale
    return (dayRoom.bottom + 12) * scale - max(0f, dayRoom.top * scale - title)
}

/** Links a panel to the room behind it: the room moves to stay visible above [panelTop]. */
@Stable
internal class RoomView {
    var panelTop by mutableFloatStateOf(Float.NaN)
    fun panelTop(height: Float) = if (panelTop.isNaN()) height * 0.6f else panelTop
}

/** Everything in the room. Without [life], a still picture. */
@Composable
internal fun RoomScene(art: RoomArt, state: RoomState, wall: List<MediaItem>, view: RoomView, life: RoomLife?, opening: () -> Float, modifier: Modifier) {
    val resources = LocalResources.current
    val painter = remember(art, resources) { RoomPainter(art, resources) }
    val books = appearing(art.books, state.books)
    val boxes = appearing(art.boxes, state.boxes)
    val floor = appearing(art.photos, state.arrivals)
    val hung = wall.take(art.frames.size).mapIndexed { i, item -> key(i) { Hung(art.frames[i], rememberPicture(item, 512), arrival(item)) } }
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
            painter.paint(canvas, life, books, boxes, floor, hung, bajou)
            canvas.restore()
        }
    }
}

/** A photo in its frame. [shown] goes from 0 to 1 as it is hung. */
internal class Hung(val frame: FrameLayer, val photo: Bitmap?, val shown: () -> Float)

/** Photos already there when the room opens do not move. */
@Composable
private fun arrival(item: MediaItem): () -> Float {
    val first = remember { item.key }
    val shown = remember(item.key) { Animatable(if (item.key == first) 1f else 0f) }
    LaunchedEffect(item.key) { shown.animateTo(1f, spring(0.6f, Spring.StiffnessMediumLow)) }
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

/** Draws the room in the pixels of its picture. Keeps its buffers: it works for each frame. */
private class RoomPainter(private val art: RoomArt, private val resources: Resources) {
    private val room = Mesh(art.relief)
    private val bodies = HashMap<BajouArt, Mesh>()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.PLUS }
    private val soft = Paint(Paint.FILTER_BITMAP_FLAG)
    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.MODULATE }
    private var tiltX = 0f
    private var tiltY = 0f

    private fun picture(id: Int) = RoomPictures.get(resources, id)

    fun paint(canvas: Canvas, life: RoomLife?, books: Appearing, boxes: Appearing, floor: Appearing, hung: List<Hung>, bajou: BajouArt) {
        val time = life?.time ?: 0f
        tiltX = (life?.tiltX ?: 0f) * SHIFT_X
        tiltY = (life?.tiltY ?: 0f) * SHIFT_Y
        outside(canvas, time)
        room(canvas, time)
        pieces(canvas, books, 28f)
        for (photo in hung) hang(canvas, photo)
        pieces(canvas, boxes, 60f)
        pieces(canvas, floor, 60f)
        val pose = pose(time, time - (life?.pokedAt ?: 0f), bajou.smiling)
        bajou(canvas, bajou, pose)
        if (time > 0f) lights(canvas, time, steams = bajou.smiling)
    }

    private fun layer(canvas: Canvas, layer: Layer, up: Float = 0f, alpha: Float = 1f) {
        paint.alpha = (alpha * 255).toInt()
        canvas.drawBitmap(picture(layer.picture), layer.x + layer.relief * tiltX, layer.y + layer.relief * tiltY - up, paint)
        paint.alpha = 255
    }

    private fun outside(canvas: Canvas, time: Float) {
        val outside = art.outside
        val window = outside.window
        canvas.save()
        canvas.clipRect(window.left - 40, window.top - 40, window.right + 40, window.bottom + 40)
        layer(canvas, outside.sky)
        outside.clouds.forEachIndexed { i, id ->
            val cloud = picture(id)
            // From one side of the window to the other, then again.
            val way = window.width + cloud.width + 40
            val x = window.left - cloud.width - 20 + (way * (0.62f - 0.37f * i) + time * (9f - 3 * i)) % way
            canvas.drawBitmap(cloud, x + outside.sky.relief * tiltX, window.top + 40 + 95 * i + outside.sky.relief * tiltY, paint)
        }
        layer(canvas, outside.hills)
        canvas.restore()
    }

    private fun room(canvas: Canvas, time: Float) {
        room.draw(canvas, picture(art.room), 0f, 0f, paint) { x, y, near ->
            var dx = near * tiltX
            // A light draught: the bottom of the curtains moves most.
            if (time > 0f) for (curtain in art.curtains) if (x > curtain.left && x < curtain.right && y > curtain.top && y < curtain.bottom + 30) {
                val down = (y - curtain.top) / curtain.height
                val middle = sin((x - curtain.left) / curtain.width * PI.toFloat())
                dx += 7f * down * down * middle * (sin(time * 0.9f + down * 2.5f) + 0.4f * sin(time * 1.7f))
            }
            move(dx, near * tiltY)
        }
    }

    private fun pieces(canvas: Canvas, pieces: Appearing, drop: Float) {
        val count = pieces.count()
        for (i in 0 until pieces.needed) {
            val shown = (count - i).coerceIn(0f, 1f)
            if (shown > 0f) layer(canvas, pieces.layers[i], up = drop * (1 - landing(shown)), alpha = min(1f, shown * 2))
        }
    }

    /** The frame holds white paper lit like the rest of the room: multiplying gives the photo the same light. */
    private fun hang(canvas: Canvas, hung: Hung) {
        val shown = hung.shown()
        // On their own layer, so that the photo stays inside what is visible of its frame: a curtain can hide a part.
        canvas.saveLayerAlpha(null, (shown.coerceIn(0f, 1f) * 255).toInt())
        canvas.translate(0f, -26f * (1 - shown))
        layer(canvas, hung.frame.layer)
        canvas.translate(hung.frame.layer.relief * tiltX, hung.frame.layer.relief * tiltY)
        hung.photo?.let { photo(canvas, it, hung.frame.corners) }
        canvas.restore()
    }

    private fun photo(canvas: Canvas, photo: Bitmap, corners: FloatArray) {
        val frameRatio = (corners[2] - corners[0]) / (corners[7] - corners[1])
        val width = min(photo.width.toFloat(), photo.height * frameRatio)
        val height = width / frameRatio
        val left = (photo.width - width) / 2
        val top = (photo.height - height) / 2
        val source = floatArrayOf(left, top, left + width, top, left + width, top + height, left, top + height)
        canvas.concat(Matrix().apply { setPolyToPoly(source, 0, corners, 0, 4) })
        canvas.clipRect(left, top, left + width, top + height)
        canvas.drawBitmap(photo, 0f, 0f, photoPaint)
    }

    private fun bajou(canvas: Canvas, bajou: BajouArt, pose: Pose) {
        val picture = picture(when (pose.face) { Face.Rest -> bajou.rest; Face.Blink -> bajou.blink; Face.Joy -> bajou.joy })
        val width = picture.width.toFloat()
        val height = picture.height.toFloat()
        val reach = abs(bajou.ears[1].x - bajou.ears[0].x) * 0.32f
        // Relief measured from Bajou itself: turning moves the nose one way and the back of the head the other.
        val mesh = bodies.getOrPut(bajou) { Mesh(bajou.relief) }
        mesh.draw(canvas, picture, bajou.x + bajou.near * tiltX, bajou.y + bajou.near * tiltY, paint) { x, y, near ->
            val up = 1 - y / height
            val belly = exp(-((up - 0.38f) / 0.25f).let { it * it })
            val head = ((up - 0.25f) / 0.6f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            val out = near - bajou.near
            val side = x - width / 2
            var dx = side * (0.014f * pose.breath * belly + pose.squash * 0.7f * up)
            var dy = -up * height * 0.006f * pose.breath + up * height * pose.squash
            dx += head * (pose.turn * (width * 0.012f + out * width * 0.055f) + out * tiltX * 1.4f)
            dy += head * (pose.nod * (height * 0.004f + out * height * 0.03f) + out * tiltY)
            bajou.ears.forEachIndexed { i, ear ->
                val away = ((x - ear.x) / reach).let { it * it } + ((y - ear.y) / reach).let { it * it }
                dx += exp(-away) * reach * 0.16f * (if (i == 0) pose.leftEar else pose.rightEar)
            }
            move(dx, dy)
        }
    }

    /** The bulbs twinkle, the lamp breathes, dust floats in its light, and the mug is hot. */
    private fun lights(canvas: Canvas, time: Float, steams: Boolean) {
        val lights = art.lights ?: return
        for (i in 0 until DUST) {
            val life = (time / (9f + i % 5) + i * 0.37f) % 1f
            val x = art.width * ((i * 0.618f) % 1f) + 40 * sin(time * 0.3f + i)
            val y = art.bottom - (art.bottom - art.top) * (0.15f + 0.75f * ((i * 0.41f + life * 0.5f) % 1f))
            val near = (i % 7) / 5f
            glow(canvas, x + near * tiltX * 2, y + near * tiltY * 2, 7f + i % 4 * 2, 0.5f * sin(life * PI.toFloat()), shine)
        }
        for (i in lights.bulbs.indices step 2) {
            val twinkle = 0.5f + 0.5f * sin(time * (0.8f + i * 0.37f % 1.1f) + i * 2.4f)
            glow(canvas, lights.bulbs[i] - tiltX, lights.bulbs[i + 1] - tiltY, 46f, 0.15f + 0.65f * twinkle * twinkle, shine)
        }
        glow(canvas, lights.lamp.x - 0.8f * tiltX, lights.lamp.y - 0.8f * tiltY, 330f, 0.22f + 0.05f * sin(time * 1.1f), shine)
        if (steams) for (i in 0 until 4) {
            val rise = (time / 3.6f + i / 4f) % 1f
            glow(canvas, lights.mug.x + 9 * sin(rise * 5 + i * 1.7f), lights.mug.y - 95 * rise, 14f + 22 * rise, 0.42f * sin(rise * PI.toFloat()), soft, white)
        }
    }

    private fun glow(canvas: Canvas, x: Float, y: Float, radius: Float, strength: Float, with: Paint, dot: Bitmap = warm) {
        with.alpha = (strength.coerceIn(0f, 1f) * 255).toInt()
        canvas.drawBitmap(dot, null, android.graphics.RectF(x - radius, y - radius, x + radius, y + radius), with)
    }

    private companion object {
        /** How far the wall moves when the phone is fully tilted, in pixels of the picture. [MARGIN] leaves the room for it. */
        const val SHIFT_X = 18f
        const val SHIFT_Y = 11f
        const val DUST = 18
        val warm by lazy { dot(Palette.Lamp.toArgb()) }
        val white by lazy { dot(-1) }

        fun dot(color: Int): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also {
            val clear = color and 0xFFFFFF
            val shader = RadialGradient(32f, 32f, 32f, intArrayOf(color, clear or 0x60000000, clear), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
            Canvas(it).drawCircle(32f, 32f, 32f, Paint().apply { this.shader = shader })
        }
    }
}

/** Falls, lands a little too far, and comes back. */
internal fun landing(progress: Float): Float {
    val left = progress - 1
    return 1 + 2.2f * left * left * left + 1.2f * left * left
}

/** A picture on a grid whose corners can move. */
private class Mesh(private val relief: Relief) {
    private val corners = FloatArray(relief.near.size * 2)
    private var dx = 0f
    private var dy = 0f

    fun move(x: Float, y: Float) { dx = x; dy = y }

    inline fun draw(canvas: Canvas, picture: Bitmap, left: Float, top: Float, paint: Paint, displace: Mesh.(x: Float, y: Float, near: Float) -> Unit) {
        var at = 0
        for (row in 0..relief.rows) for (column in 0..relief.columns) {
            val x = picture.width * column / relief.columns.toFloat()
            val y = picture.height * row / relief.rows.toFloat()
            displace(x, y, relief.near[at])
            corners[at * 2] = left + x + dx
            corners[at * 2 + 1] = top + y + dy
            at++
        }
        canvas.drawBitmapMesh(picture, relief.columns, relief.rows, corners, 0, null, 0, paint)
    }
}

/** Where Bajou is on screen, to know when a finger touches it. */
internal fun BajouArt.bounds(framing: Framing, picture: Bitmap) = Rect(
    Offset(framing.x + x * framing.scale, framing.y + y * framing.scale), Size(picture.width * framing.scale, picture.height * framing.scale),
)
