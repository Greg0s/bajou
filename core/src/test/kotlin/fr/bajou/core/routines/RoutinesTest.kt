package fr.bajou.core.routines

import fr.bajou.core.compress.CompressionJob
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Preset
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.StorageSpace
import fr.bajou.core.testing.*
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RoutinesTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = Instant.parse("2026-12-30T03:00:00Z")
    private val old = listOf(photo(1), photo(2, bytes = 6_000_000), photo(3))
    private val recent = photo(4, "2026-12-15")
    private val library = FakeMediaLibrary(*(old + recent).toTypedArray())
    private val decisions = FakeDecisionStore()
    private val compression = FakeCompressionStore()
    private val engine = FakeCompressionEngine()
    private val replacer = FakeOriginalReplacer()
    private val access = FakeWriteAccess().apply { open += 1L..100L }
    private val store = FakeRoutineStore()
    private val notices = FakeNotices()
    private var space: StorageSpace? = StorageSpace(60_000_000_000, 128_000_000_000)
    private lateinit var job: CompressionJob

    private fun TestScope.routines(vararg active: Routine): Routines {
        job = CompressionJob(engine, replacer, compression, { folder.root }, backgroundScope)
        return Routines(library, Triage(library, decisions), compression, job, { space }, access, store, notices) { now }
            .also { for (routine in active) it.turn(routine, true) }
    }

    @Test fun `a night lightens the old files with the chosen setting`() = runTest {
        compression.choose(Preset.Light.id)
        decisions.decide(old[2].key, Verdict.Discard, null)
        routines(Routine.Night).night()
        assertEquals("best gain first, nothing recent, nothing about to go", listOf(2L, 1L), replacer.replaced)
        assertTrue(engine.asked.all { it.second == CompressionSettings.Light })
        assertEquals(NightReport(now, 2, 7_500_000), store.memory.value.lastNight)
        assertNull("no result screen in the morning", job.state.value)
        assertEquals(emptyList<String>(), notices.shown)
    }

    @Test fun `a night leaves alone what the person wants as it is`() = runTest {
        compression.leftAlone.add(listOf(old[1].key))
        routines(Routine.Night).night()
        assertEquals(listOf(1L, 3L), replacer.replaced)
    }

    @Test fun `someone who keeps the originals never finds them replaced in the morning`() = runTest {
        compression.setOriginals(Originals.Keep)
        val routines = routines(Routine.Night, Routine.RightAfter)
        routines.night()
        assertEquals(emptyList<Any>(), engine.asked)
        access.open.clear()
        assertEquals("no access asked for nothing", emptyList<MediaItem>(), routines.toUnlock(10))
        now += Duration.ofHours(1)
        library.add(photo(9, "2026-12-30").copy(addedAt = now))
        routines.filesChanged()
        assertEquals(listOf("copies of 1"), notices.shown)

        access.open += 1L..100L
        compression.setOriginals(Originals.Remove)
        routines.night()
        assertEquals("nights go on by themselves", listOf(2L, 1L, 3L), replacer.replaced)
    }

    @Test fun `nothing runs while switched off`() = runTest {
        library.add(photo(9, "2026-12-30"))
        routines().run { night(); weekly(); filesChanged(); assertEquals(emptyList<MediaItem>(), toUnlock(10)) }
        assertEquals(emptyList<Any>(), engine.asked)
        assertEquals(emptyList<String>(), notices.shown)
    }

    @Test fun `a night stopped by Android keeps what is done and goes on later`() = runTest {
        engine.held[1] = CompletableDeferred()
        val routines = routines(Routine.Night)
        val night = async { routines.night() }
        job.state.first { it?.current?.id == 1L }
        job.stop(); night.await()
        assertEquals(1, store.memory.value.lastNight!!.compressed)
        engine.held.clear()
        routines.night()
        assertEquals(listOf(2L, 1L, 3L), replacer.replaced)
    }

    @Test fun `a night leaves the work of the person alone`() = runTest {
        engine.held[4] = CompletableDeferred()
        val routines = routines(Routine.Night)
        job.start(fr.bajou.core.compress.plan(listOf(recent), CompressionSettings.Optimal), CompressionSettings.Optimal)
        routines.night()
        job.state.first { it?.current == recent }
        assertEquals(listOf(4L), engine.asked.map { it.first })
    }

    @Test fun `only files Android opened are touched, and a blocked night says so once a week`() = runTest {
        val routines = routines(Routine.Night)
        access.open.clear()
        routines.night()
        now += Duration.ofDays(1); routines.night()
        assertEquals(listOf("NoAccess 3"), notices.shown)
        assertEquals(NightBlock.NoAccess, store.memory.value.block)
        now += Duration.ofDays(6); routines.night()
        assertEquals(2, notices.shown.size)
        access.open += 3; routines.night()
        assertEquals(listOf(3L), replacer.replaced)
        assertNull(store.memory.value.block)
    }

    @Test fun `a night never fills the phone`() = runTest {
        // Lightened, each of these photos weighs about 1.4 MB, kept next to its original.
        space = StorageSpace(115_198_000_000, 128_000_000_000)
        val routines = routines(Routine.Night)
        routines.night()
        assertEquals(listOf(2L), replacer.replaced)
        space = StorageSpace(127_000_000_000, 128_000_000_000)
        routines.night()
        space = null
        routines.night()
        assertEquals(listOf(2L), replacer.replaced)
        assertEquals(NightBlock.NoSpace, store.memory.value.block)
        assertEquals(listOf("NoSpace 2"), notices.shown)
    }

    @Test fun `files are unlocked ahead, ready ones first, and never asked twice`() = runTest {
        library.add(photo(5, "2026-12-01"))
        access.open.clear(); access.open += 1
        val routines = routines(Routine.Night)
        assertEquals(listOf(2L, 3L), routines.toUnlock(3).map { it.id })
        assertEquals(listOf(5L, 4L), routines.toUnlock(10).map { it.id })
        assertEquals(emptyList<Any>(), routines.toUnlock(10))
        library.add(photo(6, "2026-12-20"))
        access.silent = false
        assertEquals("a question would show", emptyList<Any>(), routines.toUnlock(10))
    }

    @Test fun `long videos and files just copied wait for the person`() {
        fun film(id: Long, minutes: Long) = video(id).copy(duration = Duration.ofMinutes(minutes), width = 1280, height = 720, sizeBytes = 900_000_000)
        val copied = photo(3).copy(addedAt = Instant.parse("2026-12-29T00:00:00Z"))
        val plan = nightPlan(listOf(film(1, 6), film(2, 5), copied), CompressionSettings.Optimal, now)
        assertEquals(listOf(2L), plan.items.map { it.id })
    }

    @Test fun `the reminder comes only when something is left to sort`() = runTest {
        val routines = routines(Routine.Weekly)
        routines.weekly()
        assertEquals(listOf("sort 4"), notices.shown)
        for (item in old + recent) decisions.decide(item.key, Verdict.Keep, null)
        routines.weekly()
        assertEquals(1, notices.shown.size)
    }

    @Test fun `the reminder is on Sunday evening at first, whatever the clock change`() {
        fun next(from: String) = nextReminder(ZonedDateTime.of(java.time.LocalDateTime.parse(from), ZoneId.of("Europe/Paris")), WeeklyTime()).toString()
        assertEquals("2027-01-03T21:00+01:00[Europe/Paris]", next("2026-12-30T03:00"))
        assertEquals("2027-01-03T21:00+01:00[Europe/Paris]", next("2027-01-03T20:59"))
        assertEquals("2027-01-10T21:00+01:00[Europe/Paris]", next("2027-01-03T21:00"))
        assertEquals("2027-03-28T21:00+02:00[Europe/Paris]", next("2027-03-27T12:00"))
    }

    @Test fun `the reminder follows the chosen day and time`() = runTest {
        val routines = routines(Routine.Weekly)
        routines.remindAt(WeeklyTime(DayOfWeek.WEDNESDAY, LocalTime.of(18, 30)))
        val at = store.memory.value.weeklyAt
        fun next(from: String) = nextReminder(ZonedDateTime.parse(from), at).toLocalDateTime().toString()
        assertEquals("the same day, later", "2026-12-30T18:30", next("2026-12-30T18:29+01:00[Europe/Paris]"))
        assertEquals("too late today", "2027-01-06T18:30", next("2026-12-30T18:30+01:00[Europe/Paris]"))
        routines.turn(Routine.Weekly, false); routines.turn(Routine.Weekly, true)
        assertEquals("kept while switched off", at, store.memory.value.weeklyAt)
    }

    @Test fun `new shots are offered once, together`() = runTest {
        library.add(photo(5, "2026-12-29"))
        now = Instant.parse("2026-12-29T18:00:00Z")
        val routines = routines(Routine.RightAfter)
        routines.filesChanged()
        assertEquals("taken before the switch", emptyList<String>(), notices.shown)
        fun shot(id: Long, at: String, folder: String = "DCIM/Camera/") = photo(id, folder = folder).copy(takenAt = Instant.parse(at), addedAt = Instant.parse(at))
        library.add(shot(6, "2026-12-29T19:00:00Z"))
        library.add(shot(7, "2026-12-29T19:00:30Z", "Pictures/Messages/"))
        now = Instant.parse("2026-12-29T19:01:00Z")
        routines.filesChanged(); routines.filesChanged()
        library.add(shot(8, "2026-12-29T19:05:00Z"))
        routines.filesChanged()
        assertEquals(setOf(6L, 8L), routines.fresh().first.items.mapTo(HashSet()) { it.id })
        assertEquals(listOf("fresh 1", "fresh 2"), notices.shown)
        now += Duration.ofDays(2)
        assertEquals(emptyList<Any>(), routines.fresh().first.items)
    }
}
