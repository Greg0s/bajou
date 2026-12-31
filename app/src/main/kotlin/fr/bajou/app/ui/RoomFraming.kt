package fr.bajou.app.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import fr.bajou.core.triage.Cheeks
import kotlin.math.max
import kotlin.math.min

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
