package fr.bajou.app.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import fr.bajou.core.triage.Cheeks
import java.lang.ref.SoftReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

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
