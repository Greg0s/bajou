package fr.bajou.app

import androidx.compose.ui.geometry.Offset
import fr.bajou.app.ui.Face
import fr.bajou.app.ui.RoomLife
import fr.bajou.app.ui.Spot
import fr.bajou.app.ui.TOUCHED_SECONDS
import fr.bajou.app.ui.dayRoom
import fr.bajou.app.ui.eveningRoom
import fr.bajou.app.ui.MORE_FLOOR
import fr.bajou.app.ui.frame
import fr.bajou.app.ui.jump
import fr.bajou.app.ui.landing
import fr.bajou.app.ui.pose
import fr.bajou.app.ui.softly
import fr.bajou.app.ui.stillPose
import fr.bajou.app.ui.sway
import fr.bajou.app.ui.wave
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomLifeTest {
    private val moments = List(60 * 60) { (it + 1) / 60f }

    @Test fun bajouBlinksButKeepsItsEyesOpenMostOfTheTime() {
        val closed = moments.count { pose(it, emptyList(), smiling = false).face == Face.Blink }
        assertTrue("$closed of ${moments.size}", closed in moments.size / 100..moments.size / 15)
    }

    @Test fun theFaceMovesWithoutJumps() {
        val poses = moments.map { pose(it, emptyList(), smiling = false) }
        for ((a, b) in poses.zipWithNext()) {
            assertTrue(kotlin.math.abs(a.turn - b.turn) < 0.09f)
            assertTrue(kotlin.math.abs(a.breath - b.breath) < 0.05f)
        }
        assertTrue(poses.maxOf { it.turn } - poses.minOf { it.turn } > 0.8f)
    }

    @Test fun aTouchMakesBajouSmileForAMoment() {
        assertEquals(Face.Joy, pose(20f, listOf(0.5f), smiling = false).face)
        assertEquals(0f, pose(20f, listOf(TOUCHED_SECONDS + 0.1f), smiling = false).squash)
    }

    @Test fun withoutAnimationsTheRoomIsAPicture() {
        assertEquals(stillPose(true), pose(0f, listOf(0f), smiling = true))
        val life = RoomLife()
        life.poke()
        assertTrue(life.pokes().isEmpty())
    }

    @Test fun aPhoneLeftAloneStopsDrawingUntilItIsTouched() {
        val life = RoomLife()
        repeat(60 * 31) { life.advance(1 / 60f) }
        assertTrue(life.asleep)
        life.wake()
        assertFalse(life.asleep)
    }

    @Test fun aSlowPhoneRestsAfterTheSameTime() {
        val life = RoomLife()
        repeat(5 * 31) { life.advance(1 / 5f) }
        assertTrue("five frames per second", life.asleep)
    }

    @Test fun comingBackAfterAPauseDoesNotFindAFrozenRoom() {
        val life = RoomLife()
        life.advance(1 / 60f)
        life.advance(3_600f)
        assertFalse(life.asleep)
        assertTrue("it goes on from where it was", life.time < 1f)
    }

    @Test fun aTouchedThingMovesThenComesBackToRest() {
        val life = RoomLife()
        life.advance(0.05f)
        assertTrue("nothing was touched", !life.touching(Spot.Lamp))
        life.touch(Spot.Lamp, 1_177f)
        repeat(30) { life.advance(1 / 60f) }
        assertEquals("an answer gets every frame", 0.5f, life.sumOf(Spot.Lamp) { since, _ -> since }, 0.001f)
        assertTrue(!life.touching(Spot.Plant))
        repeat(60 * 4) { life.advance(1 / 60f) }
        assertTrue(!life.touching(Spot.Lamp))
        for (at in listOf(-1f, 0f, TOUCHED_SECONDS + 0.1f)) {
            assertEquals(0f, sway(at, 10f, 2f), 0f)
            assertEquals(0f, jump(at), 0f)
        }
        assertTrue("the wave reaches the next book later", wave(0.1f, 0) > wave(0.1f, 2))
    }

    /** Eight taps per second on [target], then nothing: what [answer] gives for each frame. */
    private fun hammer(target: Any, answer: (RoomLife) -> Float): List<Float> {
        val life = RoomLife()
        life.advance(0.05f)
        return List(60 * 6) { frame ->
            if (frame < 150 && frame % 7 == 0) if (target is Spot) life.touch(target, 500f) else life.poke()
            life.advance(1 / 60f)
            answer(life)
        }
    }

    private fun List<Float>.steps() = zipWithNext { a, b -> kotlin.math.abs(b - a) }.max()

    @Test fun manyQuickTouchesMoveWithoutJumps() {
        val answers = listOf<(Float) -> Float>({ sway(it, 4.4f, 1.4f) }, { sway(it, 7f, 2f) }, ::jump)
        for (answer in answers) {
            val alone = List(60 * 4) { answer(it / 60f) }
            val many = hammer(Spot.Lamp) { it.felt(Spot.Lamp, 1f, answer) }
            assertTrue("never goes wild: ${many.max()}", many.all { it in -1.5f..1.5f })
            assertTrue("${many.steps()} in one frame, against ${alone.steps()} for one touch", many.steps() < alone.steps() * 2)
            assertEquals("comes back to rest", 0f, many.last(), 0.02f)
        }
    }

    @Test fun bajouKeepsSmilingWhileItIsTouchedManyTimes() {
        val faces = mutableListOf<Face>()
        val squash = hammer(Unit) { life -> pose(life.time, life.pokes(), smiling = false).also { faces += it.face }.squash }
        assertTrue("no flicker between two touches", faces.subList(5, 150).all { it == Face.Joy })
        assertTrue("${squash.steps()}", squash.steps() < 0.02f)
        assertEquals(0f, squash.last(), 0.001f)
    }

    @Test fun oneTouchKeepsItsFullStrength() = assertEquals(1f, softly(1f, 1f), 0.06f)

    @Test fun bajouLeansSoftlyTowardsTheHandAndComesBack() {
        val life = RoomLife()
        life.advance(0.05f)
        val poses = List(60 * 8) { frame ->
            val along = sin(frame / 20f)
            if (frame < 180) life.pet(Offset(600 + 150 * along, 1_000f), Offset(150 * (along - sin((frame - 1) / 20f)), 0f))
            life.advance(1 / 60f)
            pose(life.time, life.pokes(), smiling = false, life.petting.level, Offset(((life.petting.at.x - 600) / 150).coerceIn(-1f, 1f), 0f))
        }
        assertTrue("eyes closed under the hand", poses.subList(20, 180).all { it.face == Face.Joy })
        assertTrue("the head follows", poses.subList(20, 180).run { maxOf { it.turn } > 0.7f && minOf { it.turn } < -0.7f })
        assertTrue(poses.map { it.turn }.steps() < 0.15f)
        assertEquals("the hand is gone", 0f, life.petting.level, 0f)
        assertTrue(poses.last().face != Face.Joy)
    }

    @Test fun theWholeRoomShowsFromWallToWall() {
        for (art in listOf(dayRoom, eveningRoom)) for ((width, height) in listOf(1080f to 2424f, 1080f to 1920f, 1344f to 2992f, 945f to 1942f)) {
            for (panelTop in listOf(height * 0.4f, height * 0.58f, height)) {
                val framing = frame(art, width, height, panelTop)
                assertTrue("no gap on the sides", framing.x <= 0 && framing.x + art.width * framing.scale >= width)
                assertTrue("no gap above or below", framing.y <= 0 && framing.y + (art.height + MORE_FLOOR) * framing.scale >= height - 0.5f)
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
