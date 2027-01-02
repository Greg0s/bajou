package fr.bajou.core.backup

import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.Preset
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.WeeklyTime
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Verdict
import java.time.Duration
import java.time.Instant
import java.time.YearMonth

/**
 * What the app knows about one file. The key alone finds it again after a reinstall. On another phone Android gives
 * new keys, so the date and the size are there to recognize it.
 */
data class SavedFile(
    val key: MediaKey,
    /** With a negative [sizeBytes], the app did not see the file when it made the backup: only the key can find it again. */
    val takenAt: Instant, val sizeBytes: Long,
    val verdict: Verdict? = null,
    /** Already compressed, or not worth it. */
    val handled: Boolean = false,
    /** Folder it waits to be moved to. */
    val plan: String? = null,
    /** Its place on the wall, from 0. */
    val frame: Int? = null,
    /** The person wants no place for it. */
    val placeless: Boolean = false,
    /** The person wants it never made lighter. */
    val leftAlone: Boolean = false,
)

data class SavedPreset(val name: String, val settings: CompressionSettings)

/** Everything the app remembers, without any photo. */
data class Backup(
    val madeAt: Instant,
    val files: List<SavedFile> = emptyList(),
    val sortedMonths: Set<YearMonth> = emptySet(),
    val folders: Set<String> = emptySet(),
    val presets: List<SavedPreset> = emptyList(),
    /** Rank of the chosen one in [presets], or the negative id of a built-in one. */
    val chosen: Int = Preset.Optimal.id.toInt(),
    val effort: PhotoEffort = PhotoEffort.Thorough,
    val sortMode: SortMode = SortMode.Grid,
    val routines: Set<Routine> = emptySet(),
    val weeklyAt: WeeklyTime = WeeklyTime(),
    val originals: Originals = Originals.Remove,
    val outputs: Outputs = Outputs(),
)

/** What a [Backup] gives on this phone, ready to be saved. */
data class Restored(
    val verdicts: Map<MediaKey, Verdict>,
    val handled: Set<MediaKey>,
    val plans: Map<MediaKey, String>,
    /** From the first frame to the last. */
    val wall: List<MediaKey>,
    val placeless: Set<MediaKey>,
    val leftAlone: Set<MediaKey>,
    /** Files of the backup that were found on this phone. */
    val found: Int,
    /** Files of the backup that are not on this phone, or that could be mistaken for another one. */
    val missing: Int,
)

/** Two phones can disagree on the time zone of a photo, never by more than this. */
private val CLOCKS_APART: Duration = Duration.ofHours(26)

/**
 * Finds the files of a backup among [items]. [decided] is what the person has already decided here: it is more recent, so it stays.
 *
 * A wrong "keep" would only hide a photo from the sorting, a wrong "discard" could cost it. So a file marked to discard
 * is only accepted when nothing differs, and comes back as a file to sort otherwise.
 */
fun Backup.restoreOn(items: List<MediaItem>, decided: Map<MediaKey, Verdict> = emptyMap()): Restored {
    val byKey = items.associateBy { it.key }
    val here = HashMap<SavedFile, MediaItem>()
    val lost = files.filter { saved -> byKey[saved.key]?.let { here[saved] = it } == null }

    // Two files with the same name and size, here or in the backup, cannot be told apart: neither is recognized.
    val taken = here.values.mapTo(HashSet()) { it.key }
    val lookalikes = items.filter { it.key !in taken }.groupBy { it.name to it.sizeBytes }
    val sure = HashSet<SavedFile>(here.keys)
    for ((look, saved) in lost.filter { it.sizeBytes >= 0 }.groupBy { it.key.name to it.sizeBytes }) {
        val item = lookalikes[look]?.singleOrNull() ?: continue
        val file = saved.singleOrNull() ?: continue
        val apart = Duration.between(file.takenAt, item.takenAt).abs()
        if (apart > CLOCKS_APART) continue
        here[file] = item
        if (apart < Duration.ofSeconds(1)) sure += file
    }

    val verdicts = here.mapNotNull { (saved, item) ->
        val verdict = saved.verdict ?: return@mapNotNull null
        if (item.key in decided || verdict == Verdict.Discard && saved !in sure) null else item.key to verdict
    }.toMap()
    return Restored(
        verdicts = verdicts,
        handled = here.filterKeys { it.handled }.values.mapTo(HashSet()) { it.key },
        // A plan only counts for a kept file. A decision made here since may say otherwise.
        plans = here.mapNotNull { (saved, item) -> saved.plan?.takeIf { verdicts[item.key] == Verdict.Keep }?.let { item.key to it } }.toMap(),
        wall = here.filterKeys { it.frame != null }.entries.sortedBy { it.key.frame }.map { it.value.key },
        placeless = here.filterKeys { it.placeless }.values.mapTo(HashSet()) { it.key },
        leftAlone = here.filterKeys { it.leftAlone }.values.mapTo(HashSet()) { it.key },
        found = here.size,
        missing = files.count { it.sizeBytes >= 0 && it !in here },
    )
}
