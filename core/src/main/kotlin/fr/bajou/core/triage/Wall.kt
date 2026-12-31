package fr.bajou.core.triage

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.media.MediaLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Remembers which photos hang on the wall, from the first frame to the last. */
interface WallStore {
    val hung: Flow<List<MediaKey>>
    suspend fun save(hung: List<MediaKey>)
}

/** The frames of the room: photos the person kept and chose to see again. The files themselves are never touched. */
class Wall(private val library: MediaLibrary, private val decisions: DecisionStore, private val store: WallStore) {
    private val writes = Mutex()

    /** Photos on the wall, from the first frame to the last. One that left the phone leaves its frame. */
    val photos: Flow<List<MediaItem>> = combine(library.items, store.hung) { items, hung ->
        val present = items.filter { it.key in hung }.associateBy { it.key }
        hung.mapNotNull(present::get)
    }.flowOn(Dispatchers.Default)

    /** Whether one more photo can hang: a frame is free and a kept photo is not on the wall yet. */
    val hasRoom: Flow<Boolean> = combine(library.items, decisions.history, store.hung) { items, history, hung ->
        val free = FRAMES - if (hung.isEmpty()) 0 else items.count { it.key in hung }
        free > 0 && items.any { it.key !in hung && it.isKeptPhoto(history) }
    }.flowOn(Dispatchers.Default)

    /** Photos to choose from for one [frame]: the one it holds, then the latest photos kept. What hangs in the other frames is left out. */
    fun choices(frame: Int): Flow<List<MediaItem>> = combine(library.items, decisions.history, photos) { items, history, photos ->
        val held = photos.getOrNull(frame)
        val hung = photos.mapTo(HashSet()) { it.key }
        listOfNotNull(held) + items.filter { it.key !in hung && it.isKeptPhoto(history) }.sortedByDescending { it.takenAt }.take(MAX_CHOICES)
    }.flowOn(Dispatchers.Default)

    private fun MediaItem.isKeptPhoto(history: TriageHistory) = kind == MediaKind.Photo && history.verdicts[key] == Verdict.Keep

    /** Hangs [item] in [frame] instead of the photo it holds, or in the first free one. */
    suspend fun hang(item: MediaItem, frame: Int) = writes.withLock {
        val present = photos.first().map { it.key }
        if (item.key in present) return@withLock
        store.save(if (frame < present.size) present.mapIndexed { i, key -> if (i == frame) item.key else key } else (present + item.key).take(FRAMES))
    }

    /** The photos after it move up by one frame. */
    suspend fun takeDown(item: MediaItem) = writes.withLock { store.save(photos.first().map { it.key } - item.key) }

    /** Hangs what was on the wall elsewhere, unless the person has already hung something here. */
    suspend fun restore(keys: List<MediaKey>) = writes.withLock { if (keys.isNotEmpty() && photos.first().isEmpty()) store.save(keys.take(FRAMES)) }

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
