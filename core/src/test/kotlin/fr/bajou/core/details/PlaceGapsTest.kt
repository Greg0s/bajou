package fr.bajou.core.details

import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.testing.photo
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceGapsTest {
    private val biarritz = GeoPoint(43.4806, -1.5569)
    private val bayonne = GeoPoint(43.4933, -1.4748)
    private val paris = GeoPoint(48.8566, 2.3522)
    private fun at(id: Long, time: String, folder: String = "DCIM/Camera/") = photo(id, folder = folder).copy(takenAt = Instant.parse("2026-08-${time}:00Z"))

    private fun gaps(vararg files: Pair<MediaItem, GeoPoint?>) =
        placeGaps(files.map { it.first }, PlaceIndex(files.associate { (item, place) -> item.key to (place?.let(KnownPlace::At) ?: KnownPlace.None) }, 0))

    @Test fun `suggests where the photos around were taken`() {
        val gap = gaps(
            at(1, "14T09:00") to biarritz, at(2, "14T10:00") to bayonne,
            at(3, "14T18:00") to null, at(4, "15T05:00") to null, at(5, "15T09:00") to biarritz,
        ).single()
        assertEquals(listOf(3L, 4L), gap.items.map { it.id })
        assertEquals("the closest in time", bayonne, gap.suggestion)
        assertEquals(3, gap.neighbors)
    }

    @Test fun `guesses nothing while travelling, or too long after`() {
        assertNull(gaps(at(1, "14T09:00") to biarritz, at(2, "14T12:00") to null, at(3, "14T18:00") to paris).single().suggestion)
        assertNull(gaps(at(1, "14T09:00") to biarritz, at(2, "16T12:00") to null).single().suggestion)
    }

    @Test fun `separate outings make separate groups, suggestions first`() {
        val found = gaps(at(1, "01T09:00") to biarritz, at(2, "01T10:00") to null, at(3, "05T10:00") to null, at(4, "05T11:00") to null, at(5, "09T10:00") to null)
        assertEquals(listOf(listOf(2L), listOf(5L), listOf(3L, 4L)), found.map { gap -> gap.items.map { it.id } })
    }

    @Test fun `leaves out received pictures, screenshots and files not read yet`() {
        val files = listOf(at(1, "01T09:00", "Pictures/WhatsApp/"), at(2, "01T09:00", "DCIM/Screenshots/"), at(3, "01T09:00"), at(4, "01T09:00"))
        val known = files.take(3).associate { it.key to if (it.id == 3L) KnownPlace.Unreadable else KnownPlace.None }
        assertEquals(emptyList<PlaceGap>(), placeGaps(files, PlaceIndex(known, 1)))
    }

    @Test fun `leaves out what the person wants without a place`() {
        val files = List(3) { at(it + 1L, "14T1$it:00") }
        val gap = placeGaps(files, PlaceIndex(files.associate { it.key to KnownPlace.None }, 0), setOf(files[1].key)).single()
        assertEquals("the others stay together", listOf(1L, 3L), gap.items.map { it.id })
    }

    @Test fun `several files move together`() {
        val files = listOf(at(2, "14T10:30"), at(1, "14T10:00"))
        val first = OffsetDateTime.parse("2020-01-01T08:00:00Z")
        val dates = shiftedDates(files, first, ZoneOffset.UTC)
        assertEquals(first, dates[files[1]])
        assertEquals(first + Duration.ofMinutes(30), dates[files[0]])
    }

    @Test fun `a file without a date keeps the one shown until now`() {
        val item = at(1, "14T10:00")
        val change = DetailsChange(place = Change.To(paris))
        assertEquals(Change.To(OffsetDateTime.parse("2026-08-14T10:00Z")), change.pinning(item, Details(null, null), ZoneOffset.UTC).date)
        val known = Details(DateTaken(java.time.LocalDateTime.parse("2026-08-14T10:00"), null), null)
        assertEquals(change, change.pinning(item, known, ZoneOffset.UTC))
    }

    @Test fun `a gap only looks at the photos around it, however large the library is`() {
        val files = List(3_000) { at(it + 1L, "01T00:00").copy(takenAt = Instant.parse("2020-01-01T00:00:00Z") + Duration.ofHours(11L * it)) }
        val places = files.associate { it.key to if (it.id % 2 == 0L) KnownPlace.At(biarritz) else KnownPlace.None }
        var reads = 0
        val counted = object : Map<MediaKey, KnownPlace> by places { override fun get(key: MediaKey) = places[key].also { reads++ } }
        assertEquals(1_500, placeGaps(files, PlaceIndex(counted, 0)).size)
        assertTrue("$reads reads", reads < 20 * files.size)
    }
}
