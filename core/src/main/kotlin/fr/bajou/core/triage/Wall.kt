package fr.bajou.core.triage

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.media.MediaLibrary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Remembers which photos hang on the wall, oldest first. */
interface WallStore {
    val hung: Flow<List<MediaKey>>
    suspend fun save(hung: List<MediaKey>)
}

/** The frames of the room: photos the person kept and chose to see again. The files themselves are never touched. */
class Wall(private val library: MediaLibrary, private val decisions: DecisionStore, private val store: WallStore) {
    private val writes = Mutex()

    /** Photos on the wall, oldest first. One that left the phone leaves its frame. */
    val photos: Flow<List<MediaItem>> = combine(library.items, store.hung) { items, hung ->
        val byKey = items.associateBy { it.key }
        hung.mapNotNull(byKey::get)
    }

    /** Photos to choose from: the ones already hung, then the ones in [favored], then the latest photos kept. */
    fun choices(favored: Set<Long>): Flow<List<MediaItem>> = combine(library.items, decisions.history, store.hung) { items, history, hung ->
        items.filter { it.kind == MediaKind.Photo && (it.key in hung || history.verdicts[it.key] == Verdict.Keep) }
            .sortedWith(compareByDescending<MediaItem> { it.key in hung }.thenByDescending { it.id in favored }.thenByDescending { it.takenAt })
            .take(MAX_CHOICES)
    }

    /** Hangs [item], or takes it down. The oldest photo makes room for a fourth one. */
    suspend fun toggle(item: MediaItem) = writes.withLock {
        val present = photos.first().map { it.key }
        store.save(if (item.key in present) present - item.key else (present + item.key).takeLast(FRAMES))
    }

    /** The same photo under a new key, after a move. */
    suspend fun follow(old: MediaKey, new: MediaKey) = writes.withLock {
        val hung = store.hung.first()
        if (old in hung) store.save(hung.map { if (it == old) new else it })
    }

    companion object {
        const val FRAMES = 3
        private const val MAX_CHOICES = 60
    }
}
