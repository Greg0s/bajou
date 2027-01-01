package fr.bajou.core.backup

import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.Metadata
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.Sound
import fr.bajou.core.compress.VideoCodec
import fr.bajou.core.compress.VideoGoal
import fr.bajou.core.compress.VideoSettings
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.WeeklyTime
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Verdict
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val noon = Instant.parse("2026-08-14T12:00:00Z")
    private fun item(id: Long, name: String = "PXL_$id.jpg", size: Long = 1_000 + id, takenAt: Instant = noon, addedAt: Instant = noon) =
        MediaItem(id, name, MediaKind.Photo, size, takenAt, addedAt, "DCIM/Camera/")
    private fun saved(item: MediaItem, verdict: Verdict? = Verdict.Keep) = SavedFile(item.key, item.takenAt, item.sizeBytes, verdict)
    private fun backup(vararg files: SavedFile) = Backup(noon, files.toList())

    /** The same file once copied to another phone: Android gives it another id and another date of arrival. */
    private fun MediaItem.onAnotherPhone(takenAt: Instant = this.takenAt) = copy(id = id + 5_000, addedAt = noon + Duration.ofDays(90), takenAt = takenAt)

    // The file

    private val full = Backup(
        noon,
        listOf(
            SavedFile(MediaKey(7, "tab\there, line\nbreak, back\\slash \\t, é.jpg", noon), noon, 12, Verdict.Discard),
            SavedFile(MediaKey(8, "b.jpg", noon), noon, 13, Verdict.Keep, handled = true, plan = "Pictures/Été 2026/", frame = 2),
            SavedFile(MediaKey(9, "c.mp4", noon), noon, 14, handled = true, placeless = true, leftAlone = true),
        ),
        setOf(YearMonth.of(2026, 8), YearMonth.of(2025, 12)), setOf("Pictures/Famille/"),
        listOf(
            SavedPreset("Archives", CompressionSettings(PhotoSettings(PhotoGoal.Weight(2_000_000), 12, false, false, Metadata.NoPlace), VideoSettings(VideoGoal.Bitrate(8_000_000), 1080, 30, VideoCodec.Hevc, Sound.Removed))),
            SavedPreset("Brut", CompressionSettings(PhotoSettings(PhotoGoal.Jpeg(80)), VideoSettings(VideoGoal.Weight(16_000_000)))),
            SavedPreset("Optimal bis", CompressionSettings.Light),
        ),
        1, PhotoEffort.Fast, SortMode.OneByOne, setOf(Routine.Weekly), WeeklyTime(DayOfWeek.TUESDAY, LocalTime.of(18, 30)), Originals.Keep, Outputs("Pictures/A\tb/", "DCIM/Camera/"),
    )

    @Test fun `what is written is read back whole`() = assertEquals(full, BackupFile.read(BackupFile.write(full).inputStream()))

    private fun problem(bytes: ByteArray) = assertThrows(BackupFile.Unreadable::class.java) { BackupFile.read(bytes.inputStream()) }.problem
    private fun packed(text: String) = java.io.ByteArrayOutputStream().also { out -> java.util.zip.GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    @Test fun `a file cut anywhere is refused`() {
        val bytes = BackupFile.write(full)
        for (length in bytes.indices) problem(bytes.copyOf(length))
    }

    @Test fun `a damaged file is refused, whatever the damage`() {
        val bytes = BackupFile.write(full)
        // After the header of the compressed file, a few bytes of which mean nothing.
        for (i in 10 until bytes.size) problem(bytes.copyOf().also { it[i] = (it[i].toInt() xor 0x55).toByte() })
    }

    @Test fun `another file, or one from a later version, is told apart`() {
        assertEquals(BackupFile.Problem.NotABackup, problem("a photo".toByteArray()))
        assertEquals(BackupFile.Problem.NotABackup, problem(ByteArray(0)))
        assertEquals(BackupFile.Problem.NotABackup, problem(packed("something else")))
        assertEquals(BackupFile.Problem.TooRecent, problem(packed("bajou-backup\t2\nend\t0\n")))
        assertEquals(BackupFile.Problem.Damaged, problem(packed("bajou-backup\t1\nfile\t1\nend\t1\n")))
    }

    @Test fun `a line from a later version does not prevent reading the rest`() =
        assertEquals(setOf(YearMonth.of(2026, 8)), BackupFile.read(packed("bajou-backup\t1\noutfit\tscarf\nmonth\t2026-08\nend\t2\n").inputStream()).sortedMonths)

    @Test fun `a backup made before places could be refused is still read`() {
        val file = BackupFile.read(packed("bajou-backup\t1\nfile\t1\ta.jpg\t0\t0\t5\tKeep\t\t\t\nend\t1\n").inputStream()).files.single()
        assertEquals(Verdict.Keep to false, file.verdict to file.placeless)
    }

    @Test fun `a large library fits in a small file`() {
        val files = List(16_000) { saved(item(it.toLong(), "PXL_20260814_%09d.jpg".format(it * 7_919L), 1_000_000 + it * 104_729L % 5_000_000, noon.plusSeconds(it * 3_571L))) }
        val bytes = BackupFile.write(Backup(noon, files))
        assertEquals(files, BackupFile.read(bytes.inputStream()).files)
        println("16,000 files: ${bytes.size} bytes")
        assertTrue("${bytes.size} bytes", bytes.size < 2_000_000)
    }

    // Finding the files again

    @Test fun `after a reinstall every file is found, even compressed since`() {
        val a = item(1)
        val b = item(2)
        val restored = backup(saved(a), saved(b, Verdict.Discard)).restoreOn(listOf(a.copy(sizeBytes = 10), b))
        assertEquals(mapOf(a.key to Verdict.Keep, b.key to Verdict.Discard), restored.verdicts)
        assertEquals(2, restored.found)
    }

    @Test fun `on another phone files are recognized by name, size and date`() {
        val a = item(1)
        val there = a.onAnotherPhone()
        val restored = backup(saved(a).copy(handled = true, plan = "Pictures/Famille/", frame = 0)).restoreOn(listOf(there))
        assertEquals(mapOf(there.key to Verdict.Keep), restored.verdicts)
        assertEquals(setOf(there.key), restored.handled)
        assertEquals(mapOf(there.key to "Pictures/Famille/"), restored.plans)
        assertEquals(listOf(there.key), restored.wall)
    }

    @Test fun `in doubt, a file to discard has to be sorted again`() {
        val a = item(1)
        val otherZone = a.onAnotherPhone(noon + Duration.ofHours(2))
        assertEquals(mapOf(otherZone.key to Verdict.Keep), backup(saved(a)).restoreOn(listOf(otherZone)).verdicts)
        assertEquals(emptyMap<MediaKey, Verdict>(), backup(saved(a, Verdict.Discard)).restoreOn(listOf(otherZone)).verdicts)
        val same = a.onAnotherPhone()
        assertEquals(mapOf(same.key to Verdict.Discard), backup(saved(a, Verdict.Discard)).restoreOn(listOf(same)).verdicts)
    }

    @Test fun `an id given to another file is not trusted`() {
        val a = item(1)
        val other = item(1, name = "other.jpg")
        val restored = backup(saved(a, Verdict.Discard)).restoreOn(listOf(other))
        assertTrue(restored.verdicts.isEmpty())
        assertEquals(1, restored.missing)
    }

    @Test fun `files that look the same are left alone`() {
        val a = item(1)
        val copies = listOf(a.onAnotherPhone(), a.onAnotherPhone().copy(id = 9_999))
        assertTrue("two here", backup(saved(a)).restoreOn(copies).verdicts.isEmpty())
        val twin = item(2, a.name, a.sizeBytes)
        assertTrue("two in the backup", backup(saved(a), saved(twin, Verdict.Discard)).restoreOn(listOf(a.onAnotherPhone())).verdicts.isEmpty())
    }

    @Test fun `another size or another day is another file`() {
        val a = item(1)
        val others = listOf(a.onAnotherPhone().copy(sizeBytes = 5), a.onAnotherPhone(noon + Duration.ofDays(3)))
        for (other in others) assertEquals(0, backup(saved(a)).restoreOn(listOf(other)).found)
    }

    @Test fun `what was decided here since stays`() {
        val a = item(1)
        val restored = backup(saved(a, Verdict.Discard).copy(plan = "Pictures/Famille/")).restoreOn(listOf(a), mapOf(a.key to Verdict.Keep))
        assertTrue(restored.verdicts.isEmpty())
        assertTrue(restored.plans.isEmpty())
    }

    @Test fun `the frames keep their order`() {
        val items = List(3) { item(it + 1L) }
        val restored = backup(saved(items[0]).copy(frame = 2), saved(items[1]).copy(frame = 0), saved(items[2]).copy(frame = 1)).restoreOn(items)
        assertEquals(listOf(items[1].key, items[2].key, items[0].key), restored.wall)
    }
}
