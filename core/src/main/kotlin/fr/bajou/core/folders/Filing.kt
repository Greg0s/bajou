package fr.bajou.core.folders

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import fr.bajou.core.sharedIn
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Puts files in folders. While sorting, this is only a plan: files move all at once, after Android asked the person. */
class Filing(
    private val library: MediaLibrary,
    private val decisions: DecisionStore,
    private val store: FolderStore,
    private val triage: Triage,
    private val mover: FileMover,
    /** Where [folders] is computed once for everyone who watches it. */
    scope: CoroutineScope? = null,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    val folders: Flow<Folders> = combine(library.items, triage.overview, store.folders, store.plans) { items, overview, mine, plans ->
        folders(items, overview.verdicts, mine, plans, now(), zone())
    }.flowOn(Dispatchers.Default).sharedIn(scope)

    /** Returns the path of the folder, existing or not, or null when [name] cannot be used. */
    suspend fun create(name: String): String? {
        val path = newFolderPath(name) ?: return null
        store.folders.first().firstOrNull { sameFolder(it, path) }?.let { return it }
        // Same name as a folder already on the phone: that one becomes the person's.
        val existing = library.items.first().firstOrNull { sameFolder(it.folder, path) }?.folder
        return (existing ?: path).also { store.add(it) }
    }

    suspend fun adopt(path: String) = store.add(path)

    /** The folder leaves the list. Its files stay where they are. */
    suspend fun release(path: String) = store.remove(path)

    /** The folder leaves the list once none of its files is left. One that received a file in the meantime stays. Returns whether it left. */
    suspend fun releaseIfEmpty(path: String): Boolean {
        if (library.items.first().any { sameFolder(it.folder, path) }) return false
        store.remove(path)
        return true
    }

    /** Call once Android has answered a trash request. Returns the files that really left: their plans go with them. */
    suspend fun settleTrashed(requested: Set<MediaKey>): Set<MediaKey> = triage.settleTrashed(requested).also { if (it.isNotEmpty()) store.unplan(it) }

    /** Remembers where [item] goes. The plan waits until the person keeps the file. */
    suspend fun plan(item: MediaItem, folder: String) = store.plan(item.key, folder)

    suspend fun unplan(key: MediaKey) = store.unplan(setOf(key))

    /** The same file under a new key, as it was copied to change folder. */
    suspend fun follow(old: MediaKey, new: MediaItem) {
        decisions.history.first().verdicts[old]?.let { triage.decide(new, it); triage.forget(setOf(old)) }
        store.plans.first()[old]?.let { store.plan(new.key, it); store.unplan(setOf(old)) }
    }

    /**
     * Moves files, once Android has let the app change them. Putting a file in a folder means keeping it.
     * Each file is settled before the next one: stopping halfway leaves the others where they were, still planned.
     * Returns how many arrived.
     */
    suspend fun move(moves: List<Move>, onProgress: (Int) -> Unit = {}): Int {
        val verdicts = decisions.history.first().verdicts
        var arrived = 0
        val gone = HashSet<Pair<MediaKey, String>>()
        try {
            moves.forEachIndexed { index, (item, folder) ->
                withContext(NonCancellable) {
                    val moved = mover.move(item, folder) ?: return@withContext
                    if (moved.key != item.key || verdicts[item.key] != Verdict.Keep) triage.decide(moved, Verdict.Keep)
                    if (moved.key != item.key) triage.forget(setOf(item.key))
                    store.unplan(setOf(item.key))
                    arrived++
                    if (moved.folder != item.folder) gone += item.key to item.folder
                }
                onProgress(index + 1)
            }
        } finally {
            library.refresh()
        }
        // The files must leave the screen before it says they are moved.
        withTimeoutOrNull(5_000) { library.items.first { items -> items.none { it.key to it.folder in gone } } }
        return arrived
    }
}
