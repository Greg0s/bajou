package fr.bajou.app

import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.Burst
import fr.bajou.app.ui.Celebrate
import fr.bajou.app.ui.LocalSparks
import fr.bajou.app.ui.SparkLayer
import fr.bajou.app.ui.Sparks
import fr.bajou.app.ui.Spot
import fr.bajou.app.ui.dayRoom
import fr.bajou.app.ui.eveningRoom
import fr.bajou.app.ui.spark
import fr.bajou.app.ui.touched
import fr.bajou.core.triage.Cheeks
import fr.bajou.core.triage.RoomState
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The small rewards, and what answers a finger in the room. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SparksTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun heartsStartUnderTheFingerAndFadeAway() {
        for (i in 0 until Burst.Hearts.pieces) {
            val start = spark(Burst.Hearts, 1, i, 0f, 412f)
            assertTrue(hypot(start.x, start.y) < 40)
            assertEquals(0f, spark(Burst.Hearts, 1, i, Burst.Hearts.seconds, 412f).alpha, 0f)
        }
    }

    @Test fun heartsMoveWithoutJumps() {
        for (seed in 0 until 20) for (i in 0 until Burst.Hearts.pieces) {
            val moments = List((Burst.Hearts.seconds * 60).toInt() + 1) { spark(Burst.Hearts, seed, i, it / 60f, 412f) }
            for ((a, b) in moments.zipWithNext()) {
                assertTrue(hypot(b.x - a.x, b.y - a.y) < 3)
                assertTrue(kotlin.math.abs(b.alpha - a.alpha) < 0.15f && kotlin.math.abs(b.size - a.size) < 2)
                assertTrue("they only go up", b.y <= a.y)
            }
        }
    }

    @Test fun anOrdinarySuccessMakesNoShow() {
        val sparks = Sparks()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalSparks provides sparks) {
                Celebrate(true)
                SparkLayer(sparks, Modifier.fillMaxSize())
            }
        }
        repeat(100) {
            compose.mainClock.advanceTimeByFrame()
            assertTrue(sparks.live.isEmpty())
        }
    }

    @Test fun aBigSuccessIsCelebratedOnceAndTheScreenRestsAfterwards() {
        val sparks = Sparks()
        val worth = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalSparks provides sparks) {
                Celebrate(worth.value, big = true)
                SparkLayer(sparks, Modifier.fillMaxSize())
            }
        }
        compose.waitForIdle()
        assertTrue(sparks.live.isEmpty())
        compose.mainClock.autoAdvance = false
        Snapshot.withMutableSnapshot { worth.value = true }
        repeat(50) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(listOf(Burst.Party), sparks.live.map { it.burst })
        compose.mainClock.advanceTimeBy(6_000)
        assertTrue(sparks.live.isEmpty())
        Snapshot.withMutableSnapshot { worth.value = false }
        compose.mainClock.advanceTimeBy(100)
        Snapshot.withMutableSnapshot { worth.value = true }
        repeat(50) { compose.mainClock.advanceTimeByFrame() }
        assertTrue("only once", sparks.live.isEmpty())
    }

    @Test fun aFingerFindsWhatItSeesInTheRoom() {
        val options = BitmapFactory.Options().apply { inScaled = false }
        val picture = { id: Int -> BitmapFactory.decodeResource(compose.activity.resources, id, options)!! }
        val full = ROOM.copy(books = 3, boxes = 7)
        fun at(x: Float, y: Float, state: RoomState = full) = dayRoom.touched(Offset(x, y), state, 0, picture)
        assertSame(dayRoom.bajou(Cheeks.Full), at(680f, 1250f))
        assertEquals(Spot.Lamp, at(1177f, 780f))
        assertEquals(Spot.LittlePlant, at(1027f, 670f))
        assertSame(dayRoom.boxes[2], at(1100f, 1400f))
        assertNull("a box that is gone", at(1230f, 1450f, full.copy(boxes = 0)))
        assertNull("no bulbs in daylight", at(680f, 490f))
        assertEquals(Spot.Bulbs, eveningRoom.touched(Offset(680f, 490f), full.copy(lit = true, cheeks = Cheeks.Light), 0, picture))
    }

    private companion object { val ROOM = RoomState(cheeks = Cheeks.Full, books = 0, boxes = 0, arrivals = 0, lit = false) }
}
