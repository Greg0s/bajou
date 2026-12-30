package fr.bajou.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.Appearing
import fr.bajou.app.ui.Hung
import fr.bajou.app.ui.RoomArt
import fr.bajou.app.ui.RoomLife
import fr.bajou.app.ui.RoomPainter
import fr.bajou.app.ui.RoomPictures
import fr.bajou.app.ui.Spot
import fr.bajou.app.ui.dayRoom
import fr.bajou.app.ui.eveningRoom
import fr.bajou.app.ui.touched
import fr.bajou.core.triage.Cheeks
import fr.bajou.core.triage.RoomState
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The photos on the wall. The first one hangs partly behind the curtain. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HungPhotosTest {
    private val resources = ApplicationProvider.getApplicationContext<android.app.Application>().resources
    private val rooms = listOf(dayRoom, eveningRoom)

    @Test fun framesAreWholeEvenBehindTheCurtain() {
        for (art in rooms) for (frame in art.frames) {
            val picture = RoomPictures.get(resources, frame.layer.picture)
            for (i in 0 until 4) {
                // Just outside the photo, on the wood.
                val x = frame.corners[i * 2] + if (i == 0 || i == 3) -6 else 6
                val y = frame.corners[i * 2 + 1] + if (i < 2) -6 else 6
                val inside = Offset(x - frame.layer.x, y - frame.layer.y)
                assertTrue("corner $i is cut", inside.x >= 0 && Color.alpha(picture.getPixel(inside.x.toInt(), inside.y.toInt())) > 250)
            }
        }
    }

    @Test fun aSwingingFrameStaysBehindTheCurtain() {
        for (art in rooms) {
            val edge = art.curtainOver(art.frames[0].layer)!!.right.toInt()
            val bare = draw(art, hung = false, seconds = 0.35f)
            for (seconds in listOf(0.35f, 1.05f)) {
                val swinging = draw(art, hung = true, seconds)
                val still = if (seconds == 0.35f) bare else draw(art, hung = false, seconds)
                val changed = (780..1040 step 4).flatMap { y -> (600 until art.width.toInt() step 2).filter { x -> swinging.getPixel(x, y) != still.getPixel(x, y) } }
                assertTrue("something swings", changed.isNotEmpty())
                assertTrue("drawn over the curtain at ${changed.min()}, before $edge", changed.min() >= edge)
            }
        }
    }

    @Test fun aFingerOnTheCurtainDoesNotFindTheFrameBehindIt() {
        val state = RoomState(cheeks = Cheeks.Full, books = 0, boxes = 0, arrivals = 0, lit = false)
        fun at(x: Float) = dayRoom.touched(Offset(x, 900f), state, 3) { RoomPictures.get(resources, it) }
        assertEquals(Spot.Window, at(680f))
        assertSame(dayRoom.frames[0].layer, at(700f))
    }

    @Test fun aFingerBesideAFrameFindsThatFrame() {
        val state = RoomState(cheeks = Cheeks.Full, books = 0, boxes = 0, arrivals = 0, lit = false)
        for (art in rooms) {
            for ((a, b) in art.frames.zipWithNext()) assertTrue("two frames want the same finger", a.reach.right <= b.reach.left)
            val second = art.frames[1]
            val beside = Offset(second.photo.right + 18, second.photo.center.y)
            assertSame(second.layer, art.touched(beside, state, 3) { RoomPictures.get(resources, it) })
            assertTrue(art.touched(beside, state, 1) { RoomPictures.get(resources, it) } !== second.layer)
        }
    }

    /** The room, [seconds] after a finger touched the first frame. */
    private fun draw(art: RoomArt, hung: Boolean, seconds: Float): Bitmap {
        val life = RoomLife().apply { advance(0.05f); touch(art.frames[0].layer, 740f); repeat((seconds * 100).roundToInt()) { advance(0.01f) } }
        val none = Appearing(emptyList(), 0) { 0f }
        val photo = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(240, 180, 90)) }
        val wall = if (hung) listOf(Hung(art.frames[0], photo) { 1f }) else emptyList()
        return Bitmap.createBitmap(art.width.toInt(), 1300, Bitmap.Config.ARGB_8888).also {
            RoomPainter(art, resources).paint(Canvas(it), life, none, none, none, wall, art.bajou.values.first())
        }
    }
}
