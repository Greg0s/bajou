package fr.bajou.core.media

import java.util.concurrent.ConcurrentHashMap

/**
 * Two parts of the app must never write the same file at once: one would silently undo the work of the other.
 * Every part that rewrites files goes through the same instance.
 */
class FilesInUse(
    /** Files left half written by a crash. Only the part that can repair them may touch them. */
    private val halfWritten: () -> Set<MediaKey> = { emptySet() },
) {
    private val held = ConcurrentHashMap.newKeySet<MediaKey>()

    /** Runs [work] while nobody else can use the file. Returns null, without running it, when the file is not free. */
    suspend fun <T : Any> use(key: MediaKey, work: suspend () -> T): T? {
        if (!held.add(key)) return null
        return try { if (key in halfWritten()) null else work() } finally { held.remove(key) }
    }
}
