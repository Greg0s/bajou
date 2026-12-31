package fr.bajou.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.Appearing
import fr.bajou.app.ui.Layer
import fr.bajou.app.ui.RoomArt
import fr.bajou.app.ui.RoomLife
import fr.bajou.app.ui.RoomPainter
import fr.bajou.app.ui.RoomPictures
import fr.bajou.app.ui.Spot
import fr.bajou.app.ui.dayRoom
import fr.bajou.app.ui.eveningRoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The things of the room must look right once they move, not only where they were rendered. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoomThingsTest {
    private val resources = ApplicationProvider.getApplicationContext<android.app.Application>().resources
    private val rooms = listOf(dayRoom, eveningRoom)
    private fun picture(layer: Layer) = RoomPictures.get(resources, layer.picture)

    @Test fun shadowsAreNotPartOfTheThingsThatMove() {
        for (art in rooms) for (thing in art.boxes + art.photos + art.books) {
            val name = resources.getResourceEntryName(thing.picture)
            assertNotNull("$name has no shadow", thing.shade)
            val alphas = picture(thing).pixels().map { Color.alpha(it) }
            // Only the thin outline is half there. A book is little more than its outline.
            val outline = if (thing in art.books) 0.2f else 0.1f
            assertTrue("$name carries its shadow", alphas.count { it in 15..200 } < outline * alphas.count { it > 200 })
        }
    }

    @Test fun boxesAreWholeWhateverHidesThem() {
        for (art in rooms) for (box in art.boxes) {
            val bitmap = picture(box)
            val rows = (0 until bitmap.height).map { y -> (0 until bitmap.width).filter { Color.alpha(bitmap.getPixel(it, y)) > 128 } }.filter { it.isNotEmpty() }
            // The sides of a box are straight: seen from here, no row starts far inside the line between the rows around it.
            for (at in 20 until rows.size - 20) {
                val left = (rows[at - 20].first() + rows[at + 20].first()) / 2
                val right = (rows[at - 20].last() + rows[at + 20].last()) / 2
                val name = resources.getResourceEntryName(box.picture)
                assertTrue("$name is cut on the left at $at", rows[at].first() <= left + 4)
                assertTrue("$name is cut on the right at $at", rows[at].last() >= right - 4)
            }
        }
    }

    @Test fun theShadowOfAJumpingPhotoStaysOnTheRug() {
        for (art in rooms) {
            val photo = art.photos.last()
            val shade = photo.shade!!
            val bare = draw(art, null, photos = art.photos.size - 1)
            val still = draw(art, null)
            val jumping = draw(art, photo)
            // Just below where the photo was. Its shadow gets lighter with the height, but it is still there.
            val x = (photo.x + picture(photo).width / 2).toInt()
            val y = (photo.y + picture(photo).height + 4).toInt()
            assertTrue(y < shade.y + 2 * picture(shade).height)
            assertTrue("the shadow left with the photo", light(bare, x, y) - light(jumping, x, y) >= (light(bare, x, y) - light(still, x, y)) / 2)
        }
    }

    @Test fun theWallStaysStillBehindAPlantThatSways() {
        for (art in rooms) {
            val still = draw(art, null)
            val swaying = draw(art, Spot.Plant)
            val leaves = picture(art.plant)
            var moved = 0
            for (y in 850 until 1300 step 3) for (x in 0 until 420 step 3) {
                val near = (-45..45 step 3).any { dx ->
                    val at = Offset(x + dx - art.plant.x, y - art.plant.y)
                    at.x >= 0 && at.y >= 0 && at.x < leaves.width && at.y < leaves.height && Color.alpha(leaves.getPixel(at.x.toInt(), at.y.toInt())) > 0
                }
                if (still.getPixel(x, y) == swaying.getPixel(x, y)) continue
                moved++
                assertTrue("the wall moves at $x, $y", near)
            }
            assertTrue("the plant sways", moved > 50)
            for (y in 850 until 1300 step 3) assertEquals("a hole at the edge", 255, Color.alpha(swaying.getPixel(0, y)))
        }
    }

    private fun light(bitmap: Bitmap, x: Int, y: Int) = bitmap.getPixel(x, y).let { (Color.red(it) + Color.green(it) + Color.blue(it)) / 3 }

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    /** The room with its photos on the rug, when what was [touched] is the furthest from its place. */
    private fun draw(art: RoomArt, touched: Any?, photos: Int = art.photos.size): Bitmap {
        val life = RoomLife().apply { advance(0.05f); touch(touched ?: "nothing", 0f); repeat(35) { advance(0.01f) } }
        fun none() = Appearing(emptyList(), 0) { 0f }
        val onRug = Appearing(art.photos, photos) { photos.toFloat() }
        return Bitmap.createBitmap(art.width.toInt(), 1760, Bitmap.Config.ARGB_8888).also {
            RoomPainter(art, resources).paint(Canvas(it), life, none(), none(), onRug, emptyList(), art.bajou.values.first())
        }
    }
}
