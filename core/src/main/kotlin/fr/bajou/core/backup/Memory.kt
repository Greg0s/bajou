package fr.bajou.core.backup

import fr.bajou.core.compress.CompressionStore
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.compress.Preset
import fr.bajou.core.folders.FolderStore
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.media.SetAsideStore
import fr.bajou.core.routines.Routines
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.SortModeStore
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.Wall
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** What the app knows about its own backups. */
data class MemoryNotes(
    /** The person has used the app, or was offered to bring back a backup. */
    val met: Boolean = false,
    val savedAt: Instant? = null,
)

interface MemoryNoteStore {
    val notes: StateFlow<MemoryNotes>
    fun update(change: (MemoryNotes) -> MemoryNotes)
}

/** What came back, for the person. */
data class Remembered(val months: Int, val handled: Int, val folders: Int, val found: Int, val missing: Int) {
    val nothing get() = months == 0 && folders == 0 && found == 0
}

/** Everything the app remembers, gathered from its stores and put back into them. Nothing here touches a photo. */
class Memory(
    private val library: MediaLibrary, private val decisions: DecisionStore, private val triage: Triage, private val wall: Wall,
    private val compression: CompressionStore, private val folders: FolderStore, private val sortModes: SortModeStore, private val routines: Routines,
    private val placeless: SetAsideStore,
    private val store: MemoryNoteStore, private val now: () -> Instant = Instant::now,
) {
    val notes get() = store.notes

    /** Whether to offer a backup first: nobody has done anything here yet. */
    suspend fun firstMeeting(): Boolean {
        if (notes.value.met) return false
        val history = decisions.history.first()
        val new = history.verdicts.isEmpty() && history.sortedMonths.isEmpty() && compression.handled.first().isEmpty()
        if (!new) meet()
        return new
    }

    fun meet() = store.update { it.copy(met = true) }

    /** To call once the file is safe. */
    fun saved(backup: Backup) = store.update { it.copy(met = true, savedAt = backup.madeAt) }

    suspend fun gather(): Backup = withContext(Dispatchers.Default) {
        val items = library.items.first().associateBy { it.key }
        val history = decisions.history.first()
        val handled = compression.handled.first()
        val plans = folders.plans.first()
        val withoutPlace = placeless.keys.first()
        val leftAlone = compression.leftAlone.keys.first()
        val frames = wall.photos.first().withIndex().associate { (i, item) -> item.key to i }
        val presets = compression.presets.first().filter { preset -> Preset.builtIn.none { it.id == preset.id } }
        val chosen = compression.chosen.first().id
        Backup(
            now(),
            (history.verdicts.keys + handled + plans.keys + frames.keys + withoutPlace + leftAlone).map { key ->
                val item = items[key]
                SavedFile(key, item?.takenAt ?: Instant.EPOCH, item?.sizeBytes ?: -1, history.verdicts[key], key in handled, plans[key], frames[key], key in withoutPlace, key in leftAlone)
            },
            history.sortedMonths, folders.folders.first(), presets.map { SavedPreset(it.name.orEmpty(), it.settings) },
            presets.indexOfFirst { it.id == chosen }.takeIf { it >= 0 } ?: chosen.toInt(),
            compression.effort.first(), sortModes.mode.first(), routines.memory.value.active, routines.memory.value.weeklyAt, compression.originals.first(), compression.outputs.first(),
        )
    }

    /**
     * Adds [backup] to what is already known here, which wins. Doing it twice changes nothing more.
     * The decisions come last: if the app stops halfway, files are left to sort again, and none is taken for sorted without the rest.
     */
    suspend fun restore(backup: Backup): Remembered = withContext(Dispatchers.Default) {
        val decided = decisions.history.first().verdicts
        val restored = backup.restoreOn(library.items.first(), decided)
        compression.markHandled(restored.handled)
        compression.leftAlone.add(restored.leftAlone)
        placeless.add(restored.placeless)
        restorePresets(backup)
        folders.restore(backup.folders, restored.plans)
        wall.restore(restored.wall.filter { (decided[it] ?: restored.verdicts[it]) == Verdict.Keep })
        sortModes.save(backup.sortMode)
        if (routines.memory.value.active.isEmpty()) {
            routines.remindAt(backup.weeklyAt)
            backup.routines.forEach { routines.turn(it, true) }
        }
        triage.restore(restored.verdicts, backup.sortedMonths)
        meet()
        Remembered(backup.sortedMonths.size, restored.handled.size, backup.folders.size, restored.found, restored.missing)
    }

    private suspend fun restorePresets(backup: Backup) {
        compression.setEffort(backup.effort)
        // Never the other way round: an older backup says nothing of this choice, and originals would go without a word.
        if (backup.originals == Originals.Keep) compression.setOriginals(Originals.Keep)
        val outputs = compression.outputs.first()
        compression.setOutputs(Outputs(outputs.photos ?: backup.outputs.photos, outputs.videos ?: backup.outputs.videos))
        val known = compression.presets.first()
        val ids = backup.presets.map { saved ->
            known.firstOrNull { it.name == saved.name && it.settings == saved.settings.with(backup.effort) }?.id ?: compression.savePreset(saved.name, saved.settings)
        }
        compression.choose(if (backup.chosen >= 0) ids.getOrElse(backup.chosen) { Preset.Optimal.id } else backup.chosen.toLong())
    }
}
