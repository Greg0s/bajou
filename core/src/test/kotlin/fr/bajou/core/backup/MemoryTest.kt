package fr.bajou.core.backup

import fr.bajou.core.compress.CompressionJob
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.Preset
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.StorageSpace
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.Routines
import fr.bajou.core.routines.WeeklyTime
import fr.bajou.core.testing.FakeCompressionEngine
import fr.bajou.core.testing.FakeCompressionStore
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeFolderStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeMemoryNoteStore
import fr.bajou.core.testing.FakeNotices
import fr.bajou.core.testing.FakeOriginalReplacer
import fr.bajou.core.testing.FakeRoutineStore
import fr.bajou.core.testing.FakeSetAsideStore
import fr.bajou.core.testing.FakeSortModeStore
import fr.bajou.core.testing.FakeWallStore
import fr.bajou.core.testing.FakeWriteAccess
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.Wall
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTest {
    private val now = Instant.parse("2026-12-31T10:00:00Z")

    /** A phone with Bajou just installed. */
    private inner class Phone(vararg items: MediaItem) {
        val library = FakeMediaLibrary(*items)
        val decisions = FakeDecisionStore()
        val folders = FakeFolderStore()
        val compression = FakeCompressionStore()
        val routineStore = FakeRoutineStore()
        val sortModes = FakeSortModeStore()
        val placeless = FakeSetAsideStore()
        val notes = FakeMemoryNoteStore()
        val triage = Triage(library, decisions) { ZoneOffset.UTC }
        val wall = Wall(library, decisions, FakeWallStore())
        private val job = CompressionJob(FakeCompressionEngine(), FakeOriginalReplacer(), compression, { error("nothing to compress") }, CoroutineScope(Dispatchers.Default))
        val routines = Routines(library, triage, compression, job, { StorageSpace(1, 2) }, FakeWriteAccess(), routineStore, FakeNotices()) { now }
        val memory = Memory(library, decisions, triage, wall, compression, folders, sortModes, routines, placeless, notes) { now }
    }

    private val photos = List(4) { photo(it + 1L) }

    private suspend fun used() = Phone(*photos.toTypedArray()).apply {
        triage.decide(photos[0], Verdict.Keep); triage.decide(photos[1], Verdict.Keep); triage.decide(photos[2], Verdict.Discard); triage.decide(photos[3], Verdict.Keep)
        compression.markHandled(photos[0].key)
        compression.setEffort(PhotoEffort.Fast); compression.setOriginals(Originals.Keep)
        compression.setOutputs(Outputs(videos = "Pictures/Films/"))
        compression.savePreset("Archives", CompressionSettings.Light)
        compression.choose(compression.savePreset("Voyages", CompressionSettings.Light))
        folders.add("Pictures/Famille/"); folders.plan(photos[1].key, "Pictures/Famille/")
        sortModes.save(SortMode.OneByOne)
        placeless.add(listOf(photos[2].key))
        compression.leftAlone.add(listOf(photos[1].key))
        wall.hang(photos[3], 0); wall.hang(photos[0], 1)
        routines.turn(Routine.Weekly, true); routines.remindAt(WeeklyTime(DayOfWeek.TUESDAY, LocalTime.of(18, 30)))
    }

    private suspend fun Phone.everything() = listOf(
        decisions.history.first(), compression.handled.first(), compression.effort.first(), compression.originals.first(), compression.outputs.first(), compression.presets.first(), compression.chosen.first(),
        folders.folders.first(), folders.plans.first(), wall.photos.first(), sortModes.mode.first(), routineStore.memory.value.active, routineStore.memory.value.weeklyAt, placeless.keys.first(), compression.leftAlone.keys.first(),
    )

    @Test fun `everything comes back after a reinstall, and a second time changes nothing`() = runBlocking {
        val old = used()
        val file = BackupFile.write(old.memory.gather())
        val new = Phone(*photos.toTypedArray())
        repeat(2) {
            val back = new.memory.restore(BackupFile.read(file.inputStream()))
            assertEquals(Remembered(months = 1, handled = 1, folders = 1, found = 4, missing = 0), back)
            assertEquals(old.everything(), new.everything())
        }
    }

    @Test fun `a built-in setting stays chosen`() = runBlocking {
        val old = Phone().apply { compression.choose(Preset.Light.id) }
        val new = Phone().apply { memory.restore(old.memory.gather()) }
        assertEquals(Preset.Light.id, new.compression.chosen.first().id)
    }

    @Test fun `undoing a restored decision keeps the month sorted`() = runBlocking {
        val new = Phone(*photos.toTypedArray()).apply { memory.restore(used().memory.gather()) }
        for (photo in photos) new.triage.undo(photo.key)
        assertEquals(setOf(YearMonth.of(2026, 8)), new.decisions.history.first().sortedMonths)
    }

    /** With access to some photos only, the others are not in the library. */
    @Test fun `a file out of sight is remembered too`() = runBlocking {
        val old = used().apply { library.remove(photos[0]) }
        val backup = old.memory.gather()
        val here = Phone(*photos.toTypedArray())
        assertEquals(4, here.memory.restore(backup).found)
        assertEquals(Verdict.Keep, here.decisions.history.first().verdicts[photos[0].key])
        assertEquals("not said to be missing", 0, Phone(*photos.drop(1).toTypedArray()).memory.restore(backup).missing)
    }

    @Test fun `what the person did here since wins`() = runBlocking {
        val here = Phone(*photos.toTypedArray())
        here.triage.decide(photos[0], Verdict.Discard); here.triage.decide(photos[1], Verdict.Keep); here.wall.hang(photos[1], 0)
        here.routines.turn(Routine.Night, true)
        here.memory.restore(used().memory.gather())
        assertEquals(Verdict.Discard, here.decisions.history.first().verdicts[photos[0].key])
        assertEquals(listOf(photos[1]), here.wall.photos.first())
        assertEquals(setOf(Routine.Night), here.routineStore.memory.value.active)
    }

    /** A backup from before this choice existed says nothing of it, and nobody should lose originals they asked to keep. */
    @Test fun `a backup never stops keeping the originals`() = runBlocking {
        val here = Phone().apply { compression.setOriginals(Originals.Keep) }
        here.memory.restore(Phone().memory.gather())
        assertEquals(Originals.Keep, here.compression.originals.first())
    }

    @Test fun `a folder chosen here wins over the one of the backup`() = runBlocking {
        val here = Phone().apply { compression.setOutputs(Outputs(videos = "DCIM/Camera/")) }
        here.memory.restore(Phone().apply { compression.setOutputs(Outputs("Pictures/A/", "Pictures/B/")) }.memory.gather())
        assertEquals(Outputs("Pictures/A/", "DCIM/Camera/"), here.compression.outputs.first())
    }

    @Test fun `a photo discarded here does not come back on the wall`() = runBlocking {
        val here = Phone(*photos.toTypedArray()).apply { triage.decide(photos[3], Verdict.Discard) }
        here.memory.restore(used().memory.gather())
        assertEquals(listOf(photos[0]), here.wall.photos.first())
    }

    @Test fun `a backup is offered once, to someone who has done nothing yet`() = runBlocking {
        val new = Phone(*photos.toTypedArray())
        assertTrue(new.memory.firstMeeting())
        new.memory.meet()
        assertFalse(new.memory.firstMeeting())
        // They used a version that did not know about backups.
        assertFalse(used().memory.firstMeeting())
    }

    @Test fun `the date is only kept once the file is safe`() = runBlocking {
        val phone = used()
        val backup = phone.memory.gather()
        assertNull(phone.memory.notes.value.savedAt)
        phone.memory.saved(backup)
        assertEquals(now, phone.memory.notes.value.savedAt)
    }
}
