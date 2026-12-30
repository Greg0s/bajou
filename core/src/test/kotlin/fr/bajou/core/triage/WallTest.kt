package fr.bajou.core.triage

import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeWallStore
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallTest {
    private val photos = List(5) { photo(it + 1L, "2026-08-%02d".format(it + 1)) }
    private val library = FakeMediaLibrary(*photos.toTypedArray(), video(9))
    private val decisions = FakeDecisionStore()
    private val wall = Wall(library, decisions, FakeWallStore())
    private suspend fun hung() = wall.photos.first().map { it.id }

    private suspend fun hang(count: Int) = photos.take(count).forEachIndexed { i, photo -> wall.hang(photo, i) }
    private suspend fun keepAll(except: Long = 0) {
        for (item in library.items.value) decisions.decide(item.key, if (item.id == except) Verdict.Discard else Verdict.Keep, null)
    }

    @Test fun `a frame changes without moving the others`() = runBlocking {
        hang(3)
        wall.hang(photos[3], 1)
        assertEquals(listOf(1L, 4L, 3L), hung())
        wall.hang(photos[0], 2)
        assertEquals("a photo hangs only once", listOf(1L, 4L, 3L), hung())
        wall.takeDown(photos[3])
        assertEquals(listOf(1L, 3L), hung())
    }

    @Test fun `a photo that left the phone frees its frame`() = runBlocking {
        hang(3)
        library.remove(photos[0])
        assertEquals(listOf(2L, 3L), hung())
        wall.hang(photos[3], 2)
        assertEquals(listOf(2L, 3L, 4L), hung())
    }

    @Test fun `a photo moved under a new key keeps its frame`() = runBlocking {
        hang(2)
        val moved = photos[0].copy(id = 40)
        library.replace(photos[0], moved)
        wall.follow(photos[0].key, moved.key)
        wall.follow(photos[4].key, photos[3].key)
        assertEquals(listOf(40L, 2L), hung())
    }

    @Test fun `a frame offers its photo, then the latest kept ones that hang nowhere else`() = runBlocking {
        keepAll(except = 3)
        hang(2)
        assertEquals(listOf(2L, 5L, 4L), wall.choices(1).first().map { it.id })
        assertEquals("an empty frame", listOf(5L, 4L), wall.choices(2).first().map { it.id })
    }

    @Test fun `an empty frame waits only while a kept photo can still hang`() = runBlocking {
        assertFalse("nothing was kept yet", wall.hasRoom.first())
        keepAll()
        assertTrue(wall.hasRoom.first())
        hang(3)
        assertFalse("the wall is full", wall.hasRoom.first())
        library.remove(photos[0])
        assertTrue(wall.hasRoom.first())
        library.remove(photos[3], photos[4])
        assertFalse("every kept photo already hangs", wall.hasRoom.first())
    }
}
