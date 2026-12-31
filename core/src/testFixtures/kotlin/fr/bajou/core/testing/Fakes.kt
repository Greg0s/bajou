package fr.bajou.core.testing

import fr.bajou.core.copies.CopyStore
import fr.bajou.core.copies.Fingerprint
import fr.bajou.core.folders.FileMover
import fr.bajou.core.folders.FolderStore
import fr.bajou.core.folders.sameFolder
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.SortModeStore
import fr.bajou.core.triage.TriageHistory
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.WallStore
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

class FakeMediaLibrary(vararg items: MediaItem) : MediaLibrary {
    /** What is really on the phone. [items] shows it late when [announces] is false. */
    private var actual = items.toList()
    override val items = MutableStateFlow(actual)

    /** Android sometimes tells nobody that a file moved: the list then stays stale until [refresh]. */
    var announces = true

    override fun refresh() { items.value = actual }
    override suspend fun stillPresent(keys: Set<MediaKey>) = actual.map { it.key }.filterTo(HashSet()) { it in keys }

    fun add(item: MediaItem) = change(actual + item)
    fun remove(vararg gone: MediaItem) = change(actual - gone.toSet())
    fun replace(old: MediaItem, new: MediaItem) = change(actual.map { if (it == old) new else it })
    private fun change(now: List<MediaItem>) { actual = now; if (announces) refresh() }
}

/** Follows the contract that `RoomDecisionStore` is tested against. */
class FakeDecisionStore : DecisionStore {
    override val history = MutableStateFlow(TriageHistory())
    private val completedBy = HashMap<YearMonth, MediaKey>()

    override suspend fun decide(keys: Collection<MediaKey>, verdict: Verdict, completes: Map<YearMonth, MediaKey>) {
        completes.forEach(completedBy::putIfAbsent)
        history.update { it.copy(verdicts = it.verdicts + keys.associateWith { verdict }, sortedMonths = completedBy.keys.toSet()) }
    }

    override suspend fun undo(keys: Collection<MediaKey>) {
        completedBy.values.removeAll { it in keys }
        history.update { it.copy(verdicts = it.verdicts - keys.toSet(), sortedMonths = completedBy.keys.toSet()) }
    }

    override suspend fun restore(verdicts: Map<MediaKey, Verdict>, months: Set<YearMonth>) {
        for (month in months) completedBy.putIfAbsent(month, nobody)
        history.update { it.copy(verdicts = it.verdicts + verdicts, sortedMonths = completedBy.keys.toSet()) }
    }
    private val nobody = photo(-1).key

    override suspend fun forget(keys: Set<MediaKey>) = history.update { it.copy(verdicts = it.verdicts - keys) }
}

/** Follows the contract that `RoomFolderStore` is tested against. */
class FakeFolderStore(vararg folders: String) : FolderStore {
    override val folders = MutableStateFlow(folders.toSet())
    override val plans = MutableStateFlow(emptyMap<MediaKey, String>())

    override suspend fun add(folder: String) = folders.update { it + folder }
    override suspend fun restore(folders: Set<String>, plans: Map<MediaKey, String>) {
        this.folders.update { it + folders }
        this.plans.update { it + plans }
    }
    override suspend fun remove(folder: String) {
        folders.update { it - folder }
        plans.update { plans -> plans.filterValues { it != folder } }
    }
    override suspend fun plan(key: MediaKey, folder: String) = plans.update { it + (key to folder) }
    override suspend fun unplan(keys: Set<MediaKey>) = plans.update { it - keys }
}

/** Moves files of [library] like Android: a name already taken gets a number. */
class FakeFileMover(private val library: FakeMediaLibrary) : FileMover {
    /** Files Android refuses to move. */
    var refused = emptySet<MediaItem>()

    override suspend fun move(item: MediaItem, folder: String): MediaItem? {
        if (item in refused) return null
        val taken = library.items.value.any { it.id != item.id && sameFolder(it.folder, folder) && it.name == item.name }
        val name = if (taken) item.name.replace(".", " (1).") else item.name
        return item.copy(folder = folder, name = name).also { library.replace(item, it) }
    }
}

class FakeSortModeStore(start: SortMode = SortMode.Grid) : SortModeStore {
    override val mode = MutableStateFlow(start)
    override suspend fun save(mode: SortMode) { this.mode.value = mode }
}

class FakeWallStore : WallStore {
    override val hung = MutableStateFlow(emptyList<MediaKey>())
    override suspend fun save(hung: List<MediaKey>) { this.hung.value = hung }
}

class FakeCopyStore : CopyStore {
    override val accepted = MutableStateFlow(emptyMap<Fingerprint, Int>())
    override suspend fun accept(groups: Map<Fingerprint, Int>) = accepted.update { it + groups }
}

fun photo(id: Long, day: String = "2026-08-12", bytes: Long = 4_000_000, folder: String = "DCIM/Camera/") =
    item(id, day, bytes, folder, MediaKind.Photo, "PXL_$id.jpg")

fun video(id: Long, day: String = "2026-08-12", bytes: Long = 200_000_000, folder: String = "DCIM/Camera/") =
    item(id, day, bytes, folder, MediaKind.Video, "PXL_$id.mp4")

private fun item(id: Long, day: String, bytes: Long, folder: String, kind: MediaKind, name: String): MediaItem {
    val noon: Instant = LocalDate.parse(day).atTime(12, 0).toInstant(ZoneOffset.UTC)
    return MediaItem(id, name, kind, bytes, takenAt = noon, addedAt = noon, folder = folder, width = 4080, height = 3072)
}
