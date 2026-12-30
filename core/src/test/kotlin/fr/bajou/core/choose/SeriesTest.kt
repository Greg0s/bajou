package fr.bajou.core.choose

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SeriesTest {
    private fun at(id: Long, seconds: Long, folder: String = "DCIM/Camera/") = photo(id, folder = folder).let { it.copy(takenAt = it.takenAt.plusSeconds(seconds)) }
    private fun print(name: String) = Thumbprint.of(picture(name).pixels())

    @Test fun aMovedPhoneStaysInTheSeriesAndAnotherSceneDoesNot() {
        val open = print("solo-open")
        assertTrue(open.likeness(Thumbprint.of(picture("solo-laugh").moved(0.05, 0.04, 1.05, 3.0, 0.85).pixels())) > 0.75f)
        assertTrue(open.likeness(print("fam-0")) < 0.5f)
        assertTrue(print("big-0").likeness(print("fam-0")) < 0.7f)
    }

    @Test fun plainPhotosAreNotAlike() {
        val black = Thumbprint(ByteArray(16 * 16 * 3))
        assertEquals(0f, black.likeness(black))
    }

    @Test fun onlyPhotosTakenCloseInTimeAreCompared() {
        val items = listOf(
            at(1, 0), at(2, 30), at(3, 85), at(4, 300), video(5), at(6, 1_000), at(7, 1_001),
            at(8, 2_000, "Pictures/Screenshots/"), at(9, 2_001, "Pictures/Screenshots/"),
        )
        assertEquals(listOf(listOf(6L, 7L), listOf(1L, 2L, 3L)), sittings(items).map { s -> s.map { it.id } })
    }

    @Test fun splitsASittingByScene() {
        val scenes = listOf("solo-open", "fam-0", "solo-closed", "fam-1", "big-0")
        val photos = scenes.mapIndexed { i, _ -> at(i + 1L, i * 10L) }
        val prints = photos.zip(scenes).associate { (photo, scene) -> photo.key to print(scene) }
        assertEquals(setOf(listOf(1L, 3L), listOf(2L, 4L)), series(photos, prints).map { s -> s.photos.map { it.id } }.toSet())
        assertEquals("unreadable photos are left alone", listOf(listOf(2L, 4L)), series(photos, prints - photos[0].key).map { s -> s.photos.map { it.id } })
    }

    /** Photos named after the scene they show. */
    private class Reader(private val scenes: Map<Long, Thumbprint>) : PhotoReader {
        val read = mutableListOf<Long>()
        override suspend fun prints(photos: List<MediaItem>): Map<MediaKey, Thumbprint> =
            photos.onEach { read += it.id }.associate { it.key to scenes.getValue(it.id) }
        override suspend fun faces(photo: MediaItem) = emptyList<Face>()
    }

    /** Files copied to a phone at once share one date. Comparing 1,500 of them with each other took more than a minute. */
    @Test(timeout = 10_000) fun aLargeCopyOfFilesIsReadQuickly() {
        val random = java.util.Random(1)
        val photos = List(1_500) { at(it + 1L, it / 40L) }
        val prints = photos.associate { it.key to Thumbprint(ByteArray(16 * 16 * 3).also(random::nextBytes)) }
        val twin = at(2_000, 38)
        val found = series(photos + twin, prints + (twin.key to prints.getValue(photos.last().key)))
        assertEquals(listOf(listOf(1_500L, 2_000L)), found.map { s -> s.photos.map { it.id } })
    }

    @Test fun findsSeriesLatestFirstAndForgetsThoseDecided() = runBlocking {
        val solo = print("solo-open"); val family = print("fam-0")
        val old = listOf(at(1, 0), at(2, 3)); val recent = listOf(at(3, 5_000), at(4, 5_004), at(5, 5_010))
        val reader = Reader(mapOf(1L to solo, 2L to solo, 3L to family, 4L to family, 5L to family))
        val triage = Triage(FakeMediaLibrary(*(old + recent + at(6, 90_000)).toTypedArray()), FakeDecisionStore()) { ZoneOffset.UTC }
        val similar = SimilarPhotos(triage.overview, reader)

        val steps = similar.found.transformWhile { emit(it); it.searching }.toList()
        assertEquals(listOf(true, true, false), steps.map { it.searching })
        assertEquals(listOf(emptyList(), listOf(Series(recent)), listOf(Series(recent), Series(old))), steps.map { it.series })
        assertEquals("a photo alone is never read", listOf(3L, 4L, 5L, 1L, 2L), reader.read)

        reader.read.clear()
        for (photo in recent) triage.decide(photo, Verdict.Keep)
        assertEquals(SeriesFound(listOf(Series(old)), false), similar.found.first())
        assertEquals("nothing is read twice", emptyList<Long>(), reader.read)
    }

    private fun seriesOf(vararg ids: Long) = Series(ids.map { at(it, it) })

    @Test fun aSessionGoesThroughEachSeriesOnce() {
        val a = seriesOf(1, 2); val b = seriesOf(3, 4); val c = seriesOf(5, 6)
        var session = ChoiceSession().advanced(listOf(a, b))
        assertEquals(a, session.current)
        assertEquals(b, session.next(listOf(a, b)))
        assertEquals("a new series does not replace the one on screen", a, session.advanced(listOf(c, a, b)).current)
        assertEquals(3, session.total(listOf(c, a, b)))
        session = session.finished(a, setOf(a.photos[0].key))!!
        assertNull("double tap", session.finished(a, emptySet()))
        assertEquals("decided photos may still be listed for a moment", b, session.advanced(listOf(a, b)).current)
        session = session.advanced(listOf(b)).finished(b, null)!!.advanced(listOf(b))
        assertNull("left for later, not shown again at once", session.current)
        assertEquals(2, session.total(listOf(b)))
        assertEquals(b, session.undone().current)
        assertEquals(1, session.undone().done.size)
        assertEquals(a, session.undone().undone().current)
    }
}
