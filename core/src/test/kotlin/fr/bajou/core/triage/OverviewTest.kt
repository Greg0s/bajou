package fr.bajou.core.triage

import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class OverviewTest {
    private val utc = ZoneOffset.UTC

    @Test fun `lots go from heavy videos to screenshots to months, latest first`() {
        val items = listOf(
            photo(1, "2026-06-01"), photo(2, "2026-08-01"),
            photo(3, "2026-08-02", folder = "Pictures/Screenshots/"),
            video(4, bytes = 60_000_000), video(5, bytes = 300_000_000), video(6, bytes = 5_000_000),
        )
        val lots = overview(items, TriageHistory(), utc).lots
        assertEquals(listOf("heavy-videos", "screenshots", "2026-08", "2026-06"), lots.map { it.id.code })
        assertEquals("heaviest first", listOf(5L, 4L), lots[0].items.map { it.id })
        assertEquals("a light video belongs to its month", listOf(6L, 2L), lots[2].items.map { it.id })
    }

    @Test fun `every unsorted file is in exactly one lot, whatever the library`() {
        val random = Random(7)
        repeat(50) {
            val items = List(60) { i ->
                val day = "2026-%02d-10".format(random.nextInt(1, 13))
                val folder = if (random.nextInt(4) == 0) "DCIM/Screenshots/" else "DCIM/Camera/"
                if (random.nextBoolean()) photo(i.toLong(), day, folder = folder)
                else video(i.toLong(), day, random.nextLong(1, 100_000_000), folder)
            }
            val verdicts = items.filter { random.nextInt(3) == 0 }.associate { it.key to Verdict.entries.random(random) }
            val state = overview(items, TriageHistory(verdicts), utc)
            val shown = state.lots.flatMap { it.items }
            assertEquals(shown.size, shown.toSet().size)
            assertEquals(items.filter { it.key !in verdicts }.toSet(), shown.toSet())
            assertEquals(items.filter { verdicts[it.key] == Verdict.Discard }.toSet(), state.toDiscard.toSet())
            assertTrue(state.lots.none { it.items.isEmpty() })
        }
    }

    @Test fun `a photo taken at night belongs to the month of the person's time zone`() {
        val newYear = photo(1).copy(takenAt = Instant.parse("2026-12-31T23:30:00Z"))
        assertEquals(YearMonth.of(2027, 1), newYear.month(ZoneId.of("Europe/Paris")))
        assertEquals(YearMonth.of(2026, 12), newYear.month(utc))
    }

    @Test fun `a decision never applies to another file that received the same id`() {
        val old = photo(1)
        val reused = old.copy(name = "holidays.jpg")
        val state = overview(listOf(reused), TriageHistory(mapOf(old.key to Verdict.Discard)), utc)
        assertEquals(emptyList<Any>(), state.toDiscard)
        assertEquals(1, state.pendingCount)
    }

    @Test fun `compressing a file keeps its decision`() {
        val item = photo(1)
        assertEquals(0, overview(listOf(item.copy(sizeBytes = 1)), TriageHistory(mapOf(item.key to Verdict.Keep)), utc).pendingCount)
    }

    @Test fun `the room stays tidy behind the new files`() {
        val items = List(10) { photo(it.toLong()) }
        fun room(sorted: Int) = overview(items, TriageHistory(items.take(sorted).associate { it.key to Verdict.Keep }), utc).room
        assertEquals(listOf(Room.Messy, Room.Messy, Room.Fresh, Room.Tidy), listOf(0, 7, 8, 10).map(::room))
        assertEquals(Room.Tidy, overview(emptyList(), TriageHistory(), utc).room)
    }

    @Test fun `lot codes survive a round trip`() {
        for (id in listOf(LotId.HeavyVideos, LotId.Screenshots, LotId.Month(YearMonth.of(2026, 8)))) assertEquals(id, LotId.parse(id.code))
        assertNull(LotId.parse("unknown"))
    }
}
