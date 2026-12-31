package fr.bajou.core.triage

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.flow.Flow

/** How a lot is sorted: all its files at a glance, or one after the other. */
enum class SortMode { Grid, OneByOne }

/** Remembers the way of sorting used last. */
interface SortModeStore {
    val mode: Flow<SortMode>
    suspend fun save(mode: SortMode)
}

/**
 * One sitting on a lot. The queue is fixed when it starts, so a photo taken meanwhile does not shuffle it,
 * and [history] allows unlimited undo.
 */
data class SortSession(val queue: List<MediaItem>, val history: List<MediaKey> = emptyList()) {

    /** Null when [key] was already decided here: a double tap must not count twice. */
    fun decided(key: MediaKey): SortSession? = if (key in history) null else copy(history = history + key)

    /** Files decided in the grid, where the same one can change several times. */
    fun changed(keys: Collection<MediaKey>): SortSession = copy(history = history - keys.toSet() + keys)

    fun undone(): SortSession = copy(history = history.dropLast(1))
    fun undone(keys: Collection<MediaKey>): SortSession = copy(history = history - keys.toSet())

    /** Files still on the phone, sorted or not. */
    fun present(overview: Overview): List<MediaItem> = queue.filter { it.key in overview.pending || it.key in overview.verdicts }

    fun left(overview: Overview): List<MediaItem> = queue.filter { it.key in overview.pending }

    /** First file still to sort. Files deleted elsewhere meanwhile are skipped. */
    fun current(overview: Overview): MediaItem? = queue.firstOrNull { it.key in overview.pending }

    fun count(overview: Overview, verdict: Verdict): Int = history.count { overview.verdicts[it] == verdict }
}
