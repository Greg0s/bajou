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

/**
 * One thing, and the corner where it goes in the empty room. When it moves, its shadow stays where it falls: [shade], a picture at
 * half size. So does [front], the piece of the room it is partly sunk into, like the edge of the rug.
 */
internal class Layer(@DrawableRes val picture: Int, val x: Float, val y: Float, val shade: Layer? = null, val front: Layer? = null)

/** [corners] of the photo inside the frame, clockwise from the top left. */
internal class FrameLayer(val layer: Layer, val corners: FloatArray) {
    val photo = Rect(corners[0], corners[1], corners[2], corners[5])

    /** Where a finger finds it. Any wider, it would overlap the next one. */
    val reach = photo.inflate(20f)
}

/** How near each point of Bajou is, at the corners of a grid. Measured on the 3D model, so that its head turns as it would for real. */
internal class Relief(val columns: Int, val rows: Int, text: String) {
    val near = FloatArray((columns + 1) * (rows + 1)) { (text[it] - '(') / 51f * 3.2f - 1.6f }
}

/** What is behind the hole of the [window]. */
internal class Outside(val sky: Layer, val hills: Layer, val clouds: List<Int>, val window: Rect)

/** What shines in the evening, as x and y pairs for the [bulbs]. Steam rises from the [mug]. */
internal class Lights(val bulbs: FloatArray, val lamp: Offset, val mug: Offset)

internal class BajouArt(
    @DrawableRes val rest: Int, @DrawableRes val blink: Int, @DrawableRes val joy: Int, val x: Float, val y: Float, val near: Float,
    val relief: Relief, val ears: List<Offset>, val smiling: Boolean = false, val shade: Layer? = null,
)

/** The empty room in one light, and everything that can appear in it, in order of appearance. What matters is between [top] and [bottom]. */
internal class RoomArt(
    @DrawableRes val room: Int, val width: Float, val height: Float, val top: Float, val bottom: Float,
    val outside: Outside, val curtains: List<Rect>, val plant: Layer, val lights: Lights? = null,
    val books: List<Layer>, val boxes: List<Layer>, val photos: List<Layer>, val frames: List<FrameLayer>, val bajou: Map<Cheeks, BajouArt>,
) {
    /** What must stay visible at the top: the string of lights, or by day the curtains. */
    val highest get() = if (lights != null) top else curtains.minOf { it.top } - 30

    /** The curtain that hides the left of [layer], when there is one. Its edge stays still when the curtain sways. */
    fun curtainOver(layer: Layer) = curtains.firstOrNull { layer.x > it.left && layer.x < it.right }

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

/** How much floor can be added under the picture, by stretching its last boards. The panel covers most of it. */
internal const val MORE_FLOOR = 160f

/** Where the room is on screen: [scale] pixels for one pixel of the picture, moved by [x] and [y]. */
internal data class Framing(val scale: Float, val x: Float, val y: Float) {
    /** From the screen to the room's picture. */
    fun toRoom(finger: Offset) = Offset((finger.x - x) / scale, (finger.y - y) / scale)
}

/** Shows the whole room above [panelTop]: from wall to wall, moved up when the panel is tall. */
internal fun frame(art: RoomArt, width: Float, height: Float, panelTop: Float): Framing {
    val scale = max(width / art.width, height / art.height)
    val y = (panelTop - (art.bottom + 12) * scale).coerceIn(max(-art.highest * scale, height - (art.height + MORE_FLOOR) * scale), 0f)
    return Framing(scale, (width - art.width * scale) / 2, y)
}

/** How low the room goes on screen once moved up as far as [title], the bottom of what is written over it, allows. */
internal fun roomBottom(width: Float, height: Float, title: Float, art: RoomArt): Float {
    val scale = frame(art, width, height, height).scale
    val up = min(art.highest * scale - title, (art.height + MORE_FLOOR) * scale - height)
    return (art.bottom + 12) * scale - max(0f, up)
}

/** Links a panel to the room behind it: the room moves to stay visible above [panelTop]. */
@Stable
internal class RoomView {
    var panelTop by mutableFloatStateOf(Float.NaN)
    fun panelTop(height: Float) = if (panelTop.isNaN()) height * 0.6f else panelTop
}

/**
 * What the frames show besides their photos: [empty] is one more, free, and [marked] the one being changed.
 * [onTouch] gets null for anything else in the room. Without it, the frames cannot be changed.
 */
class FrameChange(val empty: Boolean, val marked: Int? = null, val onTouch: ((Int?) -> Unit)? = null)

/** Where [frame] is on a screen of [width] by [height]. */
internal fun RoomArt.frameOnScreen(frame: Int, width: Float, height: Float, view: RoomView): Rect {
    val framing = frame(this, width, height, view.panelTop(height))
    val reach = frames[frame].reach
    val left = max(reach.left, curtainOver(frames[frame].layer)?.right ?: 0f)
    return Rect(left * framing.scale + framing.x, reach.top * framing.scale + framing.y, reach.right * framing.scale + framing.x, reach.bottom * framing.scale + framing.y)
}

/** Where the ears of Bajou are on a screen of [width] by [height], from left to right. */
internal fun RoomArt.earsOnScreen(cheeks: Cheeks, width: Float, height: Float, view: RoomView): List<Offset> {
    val framing = frame(this, width, height, view.panelTop(height))
    val bajou = bajou(cheeks)
    return bajou.ears.sortedBy { it.x }.map { Offset((bajou.x + it.x) * framing.scale + framing.x, (bajou.y + it.y) * framing.scale + framing.y) }
}

/** Everything in the room. Without [life], a still picture. */
@Composable
internal fun RoomScene(art: RoomArt, state: RoomState, wall: List<MediaItem>, frames: FrameChange?, view: RoomView, life: RoomLife?, opening: () -> Float, modifier: Modifier) {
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
            painter.paint(canvas, life, books, boxes, floor, hung, bajou)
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

/** Draws the room in the pixels of its picture. Keeps its buffers: it works for each frame. */
internal class RoomPainter(private val art: RoomArt, private val resources: Resources) {
    private val room = Mesh(34, 76)
    private val leaves = Mesh(6, 12)
    private val bodies = HashMap<BajouArt, Mesh>()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.PLUS }
    private val soft = Paint(Paint.FILTER_BITMAP_FLAG)
    private val floorFrom = android.graphics.Rect(0, (art.height - 600).toInt(), art.width.toInt(), art.height.toInt())
    private val floorTo = android.graphics.RectF(0f, art.height - 600, art.width, art.height + MORE_FLOOR)
    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.MODULATE }

    private val onIt = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.SRC_ATOP }
    private val onto = android.graphics.RectF()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f; strokeCap = Paint.Cap.ROUND }

    private fun picture(id: Int) = RoomPictures.get(resources, id)

    fun paint(canvas: Canvas, life: RoomLife?, books: Appearing, boxes: Appearing, floor: Appearing, hung: List<Hung>, bajou: BajouArt) {
        val time = life?.time ?: 0f
        outside(canvas, time)
        room(canvas, life)
        plant(canvas, life)
        floor(canvas)
        // The nearest book hides the side of the next one, and all of them are on the right of the eye.
        pieces(canvas, books, 28f, life, backwards = true, ::bookAnswer)
        for (photo in hung) hang(canvas, photo, 8 * felt(life, photo.frame.layer) { sway(it, 4.4f, 1.4f) })
        pieces(canvas, boxes, 60f, life, backwards = false, ::boxAnswer)
        pieces(canvas, floor, 60f, life, backwards = false, ::photoAnswer)
        val petting = life?.petting
        val pose = pose(time, life?.pokes().orEmpty(), bajou.smiling, petting?.level ?: 0f, if (petting == null) Offset.Zero else lean(bajou, petting.at))
        canvas.save()
        // What sits in the armchair goes along with it.
        if (bajou.smiling) canvas.translate(0f, armchair(life, bajou.x + picture(bajou.rest).width / 2, SEAT))
        bajou.shade?.let { shade(canvas, it, 1f) }
        bajou(canvas, bajou, pose, petting)
        canvas.restore()
        if (life == null || time <= 0f) return
        val flash = life.felt(Spot.Lamp, 1.2f) { 1.5f * exp(-1.6f * it) * min(1f, it * 2.5f) }
        // The lamp stands at the same place in both lights.
        if (flash > 0) eveningRoom.lights!!.lamp.let { glow(canvas, it.x, it.y, 430f, flash, shine) }
        lights(canvas, life, steams = bajou.smiling)
    }

    /** The end of the floor, stretched over [MORE_FLOOR]. */
    private fun floor(canvas: Canvas) {
        val picture = picture(art.room)
        paint.alpha = 255
        canvas.drawBitmap(picture, floorFrom, floorTo, paint)
    }

    private fun layer(canvas: Canvas, layer: Layer, up: Float = 0f, alpha: Float = 1f, turn: Float = 0f) {
        val picture = picture(layer.picture)
        paint.alpha = (alpha * 255).toInt()
        canvas.save()
        if (turn != 0f) canvas.rotate(turn, layer.x + picture.width / 2f, layer.y + picture.height - up)
        canvas.drawBitmap(picture, layer.x, layer.y - up, paint)
        canvas.restore()
        paint.alpha = 255
    }

    private fun shade(canvas: Canvas, shade: Layer, alpha: Float, with: Paint = soft) {
        val picture = picture(shade.picture)
        with.alpha = (alpha * 255).toInt()
        onto.set(shade.x, shade.y, shade.x + 2 * picture.width, shade.y + 2 * picture.height)
        canvas.drawBitmap(picture, null, onto, with)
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
            canvas.drawBitmap(cloud, x, window.top + 40 + 95 * i, paint)
        }
        layer(canvas, outside.hills)
        canvas.restore()
    }

    private fun room(canvas: Canvas, life: RoomLife?) {
        val time = life?.time ?: 0f
        fun sways(spot: Spot, speed: Float, calm: Float) = felt(life, spot) { sway(it, speed, calm) }
        val gust = 55 * sways(Spot.Window, 3.4f, 1.3f)
        val littlePlant = 15 * sways(Spot.LittlePlant, 6f, 1.7f)
        val lamp = 14 * sways(Spot.Lamp, 5f, 1.6f)
        val table = 9 * sways(Spot.Table, 7f, 2f)
        val armchair = armchair(life)
        room.draw(canvas, picture(art.room), 0f, 0f, paint) { _, x, y ->
            var dx = 0f
            var dy = 0f
            // A light draught: the bottom of the curtains moves most.
            if (time > 0f) art.curtains.forEachIndexed { i, curtain ->
                if (x > curtain.left && x < curtain.right && y > curtain.top && y < curtain.bottom + 30) {
                    val down = (y - curtain.top) / curtain.height
                    val middle = sin((x - curtain.left) / curtain.width * PI.toFloat())
                    dx += down * down * middle * (7 * sin(time * 0.9f + down * 2.5f) + 2.8f * sin(time * 1.7f) + if (i == 0) -gust else gust)
                }
            }
            // The top of each thing moves, its foot stays in place.
            if (littlePlant != 0f) dx += littlePlant * bump((x - 1027) / 95) * ((705 - y) / 80).coerceIn(0f, 1f)
            if (lamp != 0f) dx += lamp * bump((x - 1177) / 140) * ((1380 - y) / 680).coerceIn(0f, 1f).let { it * it } * ((y - 600) / 100).coerceIn(0f, 1f)
            if (table != 0f) dx += table * bump((x - 625) / 75) * ((1260 - y) / 60).coerceIn(0f, 1f)
            if (armchair != 0f) dy += armchair * inArmchair(x, y)
            move(dx, dy)
        }
    }

    /** The leaves sway over the room, which stays still behind them. Their foot, in the pot, does not move. */
    private fun plant(canvas: Canvas, life: RoomLife?) {
        val sway = 42 * felt(life, Spot.Plant) { sway(it, 4.6f, 1.5f) }
        leaves.draw(canvas, picture(art.plant.picture), art.plant.x, art.plant.y, paint) { _, x, y ->
            // The leaves that go past the edge of the picture are cut there: that end stays at the edge.
            val inside = ((art.plant.x + x) / 80).coerceAtMost(1f)
            move(sway * inside * ((1290 - art.plant.y - y) / 400).coerceIn(0f, 1f).let { it * it }, 0f)
        }
    }

    /** How far the armchair is pressed down or up. */
    private fun armchair(life: RoomLife?) = 20 * felt(life, Spot.Armchair) { sway(it, 7f, 2.6f) }

    private fun armchair(life: RoomLife?, x: Float, y: Float) = armchair(life) * inArmchair(x, y)

    private fun inArmchair(x: Float, y: Float) = bump((x - 905) / 260) * ((1480 - y) / 450).coerceIn(0f, 1f) * ((y - 960) / 70).coerceIn(0f, 1f)

    private inline fun felt(life: RoomLife?, target: Any, crossinline answer: (Float) -> Float) = life?.felt(target, 1f, answer) ?: 0f

    private fun bump(from: Float) = if (abs(from) >= 1) 0f else (1 - from * from).let { it * it }

    /** What moves a piece of a group: [answer] gives it for one touch, and several touches add up. */
    private fun pieces(
        canvas: Canvas, pieces: Appearing, drop: Float, life: RoomLife?, backwards: Boolean, answer: (touched: Int, i: Int, since: Float) -> Pair<Float, Float>,
    ) {
        val count = pieces.count()
        val shown = 0 until min(pieces.needed, ceil(count).toInt())
        val touched = if (life == null) emptyList() else pieces.layers.indices.filter { life.touching(pieces.layers[it]) }
        val ups = FloatArray(pieces.needed)
        val turns = FloatArray(pieces.needed)
        for (i in shown) {
            for (t in touched) life!!.eachTouch(pieces.layers[t]) { since -> answer(t, i, since).let { (up, turn) -> ups[i] += up; turns[i] += turn } }
            ups[i] = softly(ups[i], 24f) + drop * (1 - landing((count - i).coerceIn(0f, 1f)))
            turns[i] = softly(turns[i], 5f)
        }
        fun there(i: Int) = min(1f, (count - i) * 2)
        fun shade(i: Int) = pieces.layers[i].shade?.let { shade(canvas, it, there(i) * (1 - 0.4f * (abs(ups[i]) / HIGH).coerceAtMost(1f))) }
        fun sits(i: Int) = if (pieces.layers === art.boxes && i == ON_ARMCHAIR) armchair(life, art.boxes[i].x + 100, SEAT) else 0f
        // At rest, each shadow falls on the pieces before it.
        val still = touched.isEmpty() && !backwards
        if (!still) for (i in shown) shade(i)
        for (i in if (backwards) shown.reversed() else shown) {
            val layer = pieces.layers[i]
            canvas.save()
            canvas.translate(0f, sits(i))
            if (still) shade(i)
            if (still || backwards) layer(canvas, layer, ups[i], there(i), turns[i]) else {
                // The shadows of the pieces after it move with it: they are on it.
                val picture = picture(layer.picture)
                canvas.rotate(turns[i], layer.x + picture.width / 2f, layer.y + picture.height - ups[i])
                canvas.translate(0f, -ups[i])
                val falling = (i + 1..shown.last).filter { over(pieces.layers[it].shade, layer) }
                if (falling.isEmpty()) layer(canvas, layer, alpha = there(i)) else {
                    canvas.saveLayer(layer.x, layer.y, layer.x + picture.width, layer.y + picture.height, null)
                    layer(canvas, layer, alpha = there(i))
                    for (other in falling) shade(canvas, pieces.layers[other].shade!!, there(other), onIt)
                    canvas.restore()
                }
            }
            canvas.restore()
            layer.front?.let { layer(canvas, it, alpha = there(i)) }
        }
    }

    private fun over(shade: Layer?, layer: Layer): Boolean {
        if (shade == null) return false
        val dark = picture(shade.picture)
        val picture = picture(layer.picture)
        return shade.x < layer.x + picture.width && shade.x + 2 * dark.width > layer.x && shade.y < layer.y + picture.height && shade.y + 2 * dark.height > layer.y
    }

    /** The touched book jumps, and the others follow like a wave. */
    private fun bookAnswer(touched: Int, i: Int, since: Float) = 20 * wave(since, i - touched) to if (i == touched) 2.5f * sway(since, 7f, 2f) else 0f

    /** What stands on the touched box jumps with it. */
    private fun boxAnswer(touched: Int, i: Int, since: Float): Pair<Float, Float> {
        val above = i >= touched && abs(art.boxes[i].x - art.boxes[touched].x) < 100
        return if (!above) still else (24 * jump(since - 0.03f * (i - touched))) to 1.6f * sway(since, 7f, 2f)
    }

    private fun photoAnswer(touched: Int, i: Int, since: Float) = if (i == touched) 24 * jump(since) to 5 * sway(since, 6f, 1.8f) else still

    /** The frame holds white paper lit like the rest of the room: multiplying gives the photo the same light. */
    private fun hang(canvas: Canvas, hung: Hung, turn: Float) {
        val shown = hung.shown()
        canvas.save()
        // The curtain is part of the room's picture: whatever the frame does, it stops at its edge.
        art.curtainOver(hung.frame.layer)?.let { canvas.clipRect(it.right + 1, 0f, art.width, art.height) }
        // On their own layer, so that the photo stays inside its frame.
        canvas.saveLayerAlpha(null, (shown.coerceIn(0f, 1f) * 255).toInt())
        canvas.translate(0f, -26f * (1 - shown))
        // It swings from its nail.
        canvas.rotate(turn, (hung.frame.corners[0] + hung.frame.corners[2]) / 2, hung.frame.corners[1] - 18)
        layer(canvas, hung.frame.layer)
        mark(canvas, hung)
        hung.photo?.let { photo(canvas, it, hung.frame.corners) }
        canvas.restore()
        canvas.restore()
    }

    /** A plus on the paper of an empty frame, and a light line around the one that was touched. */
    private fun mark(canvas: Canvas, hung: Hung) {
        val photo = hung.frame.photo
        if (hung.empty) {
            line.color = Palette.InkSoft.toArgb()
            canvas.drawLine(photo.center.x - 17, photo.center.y, photo.center.x + 17, photo.center.y, line)
            canvas.drawLine(photo.center.x, photo.center.y - 17, photo.center.x, photo.center.y + 17, line)
        }
        val marked = hung.marked()
        if (marked <= 0f) return
        line.color = Palette.Lamp.copy(alpha = marked).toArgb()
        val around = photo.inflate(22f)
        canvas.drawRoundRect(around.left, around.top, around.right, around.bottom, 14f, 14f, line)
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

    /** Where [hand] is around the middle of Bajou's head, from -1 to 1 both ways. */
    private fun lean(bajou: BajouArt, hand: Offset): Offset {
        val picture = picture(bajou.rest)
        return Offset(
            ((hand.x - bajou.x) / picture.width * 2 - 1).coerceIn(-1f, 1f),
            (((hand.y - bajou.y) / picture.height - 0.35f) * 2).coerceIn(-1f, 1f),
        )
    }

    private fun bajou(canvas: Canvas, bajou: BajouArt, pose: Pose, petting: Petting?) {
        val picture = picture(when (pose.face) { Face.Rest -> bajou.rest; Face.Blink -> bajou.blink; Face.Joy -> bajou.joy })
        val width = picture.width.toFloat()
        val height = picture.height.toFloat()
        val reach = abs(bajou.ears[1].x - bajou.ears[0].x) * 0.32f
        // Relief measured from Bajou itself: turning moves the nose one way and the back of the head the other.
        val mesh = bodies.getOrPut(bajou) { Mesh(bajou.relief.columns, bajou.relief.rows) }
        mesh.draw(canvas, picture, bajou.x, bajou.y, paint) { corner, x, y ->
            val up = 1 - y / height
            val belly = exp(-((up - 0.38f) / 0.25f).let { it * it })
            val head = ((up - 0.25f) / 0.6f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            val out = bajou.relief.near[corner] - bajou.near
            val side = x - width / 2
            var dx = side * (0.014f * pose.breath * belly + pose.squash * 0.7f * up)
            var dy = -up * height * 0.006f * pose.breath + up * height * pose.squash
            dx += head * pose.turn * (width * 0.012f + out * width * 0.055f)
            dy += head * pose.nod * (height * 0.004f + out * height * 0.03f)
            bajou.ears.forEachIndexed { i, ear ->
                val away = ((x - ear.x) / reach).let { it * it } + ((y - ear.y) / reach).let { it * it }
                dx += exp(-away) * reach * 0.16f * (if (i == 0) pose.leftEar else pose.rightEar)
            }
            // The fur follows the hand. The feet stay on the ground.
            if (petting != null && petting.level > 0f) {
                val away = ((bajou.x + x - petting.at.x) / HAND).let { it * it } + ((bajou.y + y - petting.at.y) / HAND).let { it * it }
                val soft = exp(-away) * (up * 4).coerceAtMost(1f)
                dx += soft * petting.pull.x
                dy += soft * petting.pull.y
            }
            move(dx, dy)
        }
    }

    /** The bulbs twinkle, the lamp breathes, dust floats in its light, and the mug is hot. */
    private fun lights(canvas: Canvas, life: RoomLife, steams: Boolean) {
        val lights = art.lights ?: return
        val time = life.time
        for (i in 0 until DUST) {
            val age = (time / (9f + i % 5) + i * 0.37f) % 1f
            val x = art.width * ((i * 0.618f) % 1f) + 40 * sin(time * 0.3f + i)
            val y = art.bottom - (art.bottom - art.top) * (0.15f + 0.75f * ((i * 0.41f + age * 0.5f) % 1f))
            glow(canvas, x, y, 7f + i % 4 * 2, 0.5f * sin(age * PI.toFloat()), shine)
        }
        for (i in lights.bulbs.indices step 2) {
            // Touching one lights the others up, one after the other.
            val lit = softly(life.sumOf(Spot.Bulbs) { since, x -> jump(since - abs(lights.bulbs[i] - x) / 1_100) }, 1f)
            val twinkle = 0.5f + 0.5f * sin(time * (0.8f + i * 0.37f % 1.1f) + i * 2.4f)
            glow(canvas, lights.bulbs[i], lights.bulbs[i + 1], 46f + 24 * lit, 0.15f + 0.65f * twinkle * twinkle + lit, shine)
        }
        glow(canvas, lights.lamp.x, lights.lamp.y, 330f, 0.22f + 0.05f * sin(time * 1.1f), shine)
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
        val still = 0f to 0f
        const val DUST = 18

        /** Where things rest on the armchair, from the top of the room. */
        const val SEAT = 1_240f

        /** The box that rests on the armchair. */
        const val ON_ARMCHAIR = 5

        /** How far a thing jumps before its shadow is as pale as it gets. */
        const val HIGH = 24f

        /** How wide a hand is on Bajou, in pixels of the room. */
        const val HAND = 95f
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
private class Mesh(private val columns: Int, private val rows: Int) {
    private val corners = FloatArray((columns + 1) * (rows + 1) * 2)
    private var dx = 0f
    private var dy = 0f

    fun move(x: Float, y: Float) { dx = x; dy = y }

    inline fun draw(canvas: Canvas, picture: Bitmap, left: Float, top: Float, paint: Paint, displace: Mesh.(corner: Int, x: Float, y: Float) -> Unit) {
        var at = 0
        for (row in 0..rows) for (column in 0..columns) {
            val x = picture.width * column / columns.toFloat()
            val y = picture.height * row / rows.toFloat()
            displace(at, x, y)
            corners[at * 2] = left + x + dx
            corners[at * 2 + 1] = top + y + dy
            at++
        }
        canvas.drawBitmapMesh(picture, columns, rows, corners, 0, null, 0, paint)
    }
}
