package fr.magicwand.core.triage

import fr.magicwand.core.media.MediaItem
import fr.magicwand.core.media.MediaKey

/**
 * One sitting on a lot. The queue is fixed when it starts, so a photo taken meanwhile does not shuffle it,
 * and [history] allows unlimited undo.
 */
data class SortSession(val queue: List<MediaItem>, val history: List<MediaKey> = emptyList()) {

    /** Null when [key] was already decided here: a double tap must not count twice. */
    fun decided(key: MediaKey): SortSession? = if (key in history) null else copy(history = history + key)

    fun undone(): SortSession = copy(history = history.dropLast(1))

    /** First file still to sort. Files deleted elsewhere meanwhile are skipped. */
    fun current(overview: Overview): MediaItem? {
        val pending = overview.lots.flatMapTo(HashSet()) { lot -> lot.items.map { it.key } }
        return queue.firstOrNull { it.key in pending }
    }

    fun count(overview: Overview, verdict: Verdict): Int = history.count { overview.verdicts[it] == verdict }
}
