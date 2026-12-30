package fr.bajou.core.triage

import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeWallStore
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class WallTest {
    private val photos = List(5) { photo(it + 1L, "2026-08-%02d".format(it + 1)) }
    private val library = FakeMediaLibrary(*photos.toTypedArray(), video(9))
    private val decisions = FakeDecisionStore()
    private val wall = Wall(library, decisions, FakeWallStore())
    private suspend fun hung() = wall.photos.first().map { it.id }

    @Test fun `a fourth photo replaces the oldest one`() = runBlocking {
        for (photo in photos.take(4)) wall.toggle(photo)
        assertEquals(listOf(2L, 3L, 4L), hung())
        wall.toggle(photos[2])
        assertEquals(listOf(2L, 4L), hung())
    }

    @Test fun `a photo that left the phone frees its frame`() = runBlocking {
        for (photo in photos.take(3)) wall.toggle(photo)
        library.remove(photos[0])
        assertEquals(listOf(2L, 3L), hung())
        wall.toggle(photos[3])
        assertEquals(listOf(2L, 3L, 4L), hung())
    }

    @Test fun `a photo moved under a new key keeps its frame`() = runBlocking {
        for (photo in photos.take(2)) wall.toggle(photo)
        val moved = photos[0].copy(id = 40)
        library.replace(photos[0], moved)
        wall.follow(photos[0].key, moved.key)
        wall.follow(photos[4].key, photos[3].key)
        assertEquals(listOf(40L, 2L), hung())
    }

    @Test fun `only kept photos are offered, the ones just sorted first`() = runBlocking {
        for (item in library.items.value) decisions.decide(item.key, if (item.id == 3L) Verdict.Discard else Verdict.Keep, null)
        wall.toggle(photos[0])
        assertEquals(listOf(1L, 2L, 5L, 4L), wall.choices(setOf(2L)).first().map { it.id })
    }
}
