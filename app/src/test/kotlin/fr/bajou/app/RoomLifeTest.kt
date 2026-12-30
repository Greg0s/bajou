package fr.bajou.app

import fr.bajou.app.ui.Face
import fr.bajou.app.ui.Hold
import fr.bajou.app.ui.POKED_SECONDS
import fr.bajou.app.ui.RoomLife
import fr.bajou.app.ui.dayRoom
import fr.bajou.app.ui.eveningRoom
import fr.bajou.app.ui.frame
import fr.bajou.app.ui.landing
import fr.bajou.app.ui.pose
import fr.bajou.app.ui.stillPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomLifeTest {
    private val moments = List(60 * 60) { (it + 1) / 60f }

    @Test fun bajouBlinksButKeepsItsEyesOpenMostOfTheTime() {
        val closed = moments.count { pose(it, -1f, smiling = false).face == Face.Blink }
        assertTrue("$closed of ${moments.size}", closed in moments.size / 100..moments.size / 15)
    }

    @Test fun theFaceMovesWithoutJumps() {
        val poses = moments.map { pose(it, -1f, smiling = false) }
        for ((a, b) in poses.zipWithNext()) {
            assertTrue(kotlin.math.abs(a.turn - b.turn) < 0.09f)
            assertTrue(kotlin.math.abs(a.breath - b.breath) < 0.05f)
        }
        assertTrue(poses.maxOf { it.turn } - poses.minOf { it.turn } > 0.8f)
    }

    @Test fun aTouchMakesBajouSmileForAMoment() {
        assertEquals(Face.Joy, pose(20f, 0.5f, smiling = false).face)
        assertEquals(0f, pose(20f, POKED_SECONDS + 0.1f, smiling = false).squash)
    }

    @Test fun withoutAnimationsTheRoomIsAPicture() {
        assertEquals(stillPose(true), pose(0f, 0f, smiling = true))
        val life = RoomLife()
        life.poke()
        assertEquals(Float.NEGATIVE_INFINITY, life.pokedAt)
    }

    @Test fun anyWayOfHoldingThePhoneBecomesTheStraightOne() {
        val hold = Hold()
        hold.read(0f, 9.8f)
        hold.read(2f, 6f)
        repeat(30) { hold.advance(1 / 60f) }
        assertTrue("tilts at once: ${hold.x}", hold.x > 0.35f && hold.y < -0.6f)
        repeat(60 * 20) { hold.advance(1 / 60f) }
        assertEquals(0f, hold.x, 0.01f)
        assertEquals(0f, hold.y, 0.01f)
    }

    @Test fun aPhoneLeftOnATableStopsDrawing() {
        val life = RoomLife()
        life.held(0f, 9.8f)
        repeat(60 * 31) { life.held(0.02f * (it % 2), 9.8f); life.advance(1 / 60f) }
        assertTrue(life.asleep)
        life.held(1.5f, 9f)
        assertFalse(life.asleep)
    }

    @Test fun theWholeRoomShowsFromWallToWall() {
        for (art in listOf(dayRoom, eveningRoom)) for ((width, height) in listOf(1080f to 2424f, 1080f to 1920f, 1344f to 2992f, 945f to 1942f)) {
            for (panelTop in listOf(height * 0.4f, height * 0.58f, height)) {
                val framing = frame(art, width, height, panelTop)
                assertTrue("no gap on the sides", framing.x <= 0 && framing.x + art.width * framing.scale >= width)
                assertTrue("no gap above or below", framing.y <= 0 && framing.y + art.height * framing.scale >= height)
            }
        }
        val pixel9 = frame(dayRoom, 1080f, 2424f, 2424 * 0.6f)
        assertTrue("almost all of the picture's width: ${1080 / pixel9.scale}", 1080 / pixel9.scale > dayRoom.width * 0.9f)
    }

    @Test fun piecesEndWhereTheyBelong() {
        assertEquals(0f, landing(0f), 0.001f)
        assertEquals(1f, landing(1f), 0.001f)
    }
}
