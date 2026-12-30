package fr.bajou.core.testing

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.triage.DecisionStore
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
    private fun change(now: List<MediaItem>) { actual = now; if (announces) refresh() }
}

/** Follows the contract that `RoomDecisionStore` is tested against. */
class FakeDecisionStore : DecisionStore {
    override val history = MutableStateFlow(TriageHistory())
    private val completedBy = HashMap<YearMonth, MediaKey>()

    override suspend fun decide(key: MediaKey, verdict: Verdict, completes: YearMonth?) {
        if (completes != null) completedBy.putIfAbsent(completes, key)
        history.update { it.copy(verdicts = it.verdicts + (key to verdict), sortedMonths = completedBy.keys.toSet()) }
    }

    override suspend fun undo(key: MediaKey) {
        completedBy.values.removeAll { it == key }
        history.update { it.copy(verdicts = it.verdicts - key, sortedMonths = completedBy.keys.toSet()) }
    }

    override suspend fun forget(keys: Set<MediaKey>) = history.update { it.copy(verdicts = it.verdicts - keys) }
}

class FakeWallStore : WallStore {
    override val hung = MutableStateFlow(emptyList<MediaKey>())
    override suspend fun save(hung: List<MediaKey>) { this.hung.value = hung }
}

fun photo(id: Long, day: String = "2026-08-12", bytes: Long = 4_000_000, folder: String = "DCIM/Camera/") =
    item(id, day, bytes, folder, MediaKind.Photo, "PXL_$id.jpg")

fun video(id: Long, day: String = "2026-08-12", bytes: Long = 200_000_000, folder: String = "DCIM/Camera/") =
    item(id, day, bytes, folder, MediaKind.Video, "PXL_$id.mp4")

private fun item(id: Long, day: String, bytes: Long, folder: String, kind: MediaKind, name: String): MediaItem {
    val noon: Instant = LocalDate.parse(day).atTime(12, 0).toInstant(ZoneOffset.UTC)
    return MediaItem(id, name, kind, bytes, takenAt = noon, addedAt = noon, folder = folder, width = 4080, height = 3072)
}
