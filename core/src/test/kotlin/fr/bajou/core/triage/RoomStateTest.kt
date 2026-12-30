package fr.bajou.core.triage

import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.photo
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class RoomStateTest {
    private val june = List(4) { photo(it + 10L, "2026-06-10") }
    private val july = List(4) { photo(it + 20L, "2026-07-10") }
    private val august = List(2) { photo(it + 30L, "2026-08-10") }

    private fun room(items: List<MediaItem>, sorted: List<MediaItem> = emptyList(), months: Set<Int> = emptySet()) = overview(
        items, TriageHistory(sorted.associate { it.key to Verdict.Keep }, months.mapTo(HashSet()) { YearMonth.of(2026, it) }), ZoneOffset.UTC,
    ).room

    @Test fun `at the start there are only boxes`() =
        assertEquals(RoomState(books = 0, boxes = 3, arrivals = 2, lit = false, Cheeks.Full), room(june + july + august))

    @Test fun `sorting one month adds its book and removes its box`() =
        assertEquals(RoomState(books = 1, boxes = 2, arrivals = 0, lit = false, Cheeks.Full), room(june + july + august, august, setOf(8)))

    @Test fun `the light comes on once everything old is sorted`() {
        assertEquals(RoomState(books = 2, boxes = 1, arrivals = 2, lit = true, Cheeks.Half), room(june + july + august, june + july, setOf(6, 7)))
        assertEquals(RoomState(books = 3, boxes = 0, arrivals = 0, lit = true, Cheeks.Light), room(june + july + august, june + july + august, setOf(6, 7, 8)))
    }

    @Test fun `new photos take nothing away from what was sorted`() {
        val before = room(june + july, june + july, setOf(6, 7))
        val late = photo(99, "2026-06-20")
        for (added in listOf(august, listOf(late), august + late)) {
            val after = room(june + july + added, june + july, setOf(6, 7))
            assertEquals(before.books, after.books)
            assertTrue("still lit", after.lit)
            assertEquals("only the new files are on the floor", added.size, after.arrivals)
        }
    }

    @Test fun `an old month left unsorted keeps the light off`() = assertFalse(room(june + july, july, setOf(7)).lit)

    @Test fun `starting with the oldest month does not light the room`() {
        val january = photo(1, "2015-01-10")
        val months = TriageHistory(mapOf(january.key to Verdict.Keep), setOf(YearMonth.of(2015, 1)))
        assertFalse(overview(june + july + august + january, months, ZoneOffset.UTC).room.lit)
    }

    @Test fun `a phone without photos is tidy`() = assertTrue(room(emptyList()).run { tidy && lit })

    /** Comparing each file with all the others once kept a phone with 16,000 photos busy for seconds. */
    @Test(timeout = 5_000) fun `a large library stays quick to read`() {
        val month = YearMonth.of(2020, 1)
        val pending = List(200_000) { month.plusMonths(it % 80L) }
        assertEquals(2_500, roomState(pending.size, pending, emptyList(), 80).arrivals)
    }
}
