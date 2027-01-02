package fr.bajou.core.copies

import fr.bajou.core.folders.belongsToAnApp
import fr.bajou.core.folders.folderId
import fr.bajou.core.folders.isCamera
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.sharedIn
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext

/** Reads files to compare them. Never writes. */
interface CopyReader {
    /** The files that could be read. Those already read and not changed since are remembered. */
    suspend fun fingerprints(items: List<MediaItem>): Map<MediaKey, Fingerprint>

    /** The same from every byte of each file, which takes much longer. */
    suspend fun wholePrints(items: List<MediaItem>): Map<MediaKey, Fingerprint>

    /** Whether both files are there and hold exactly the same bytes, read now. */
    suspend fun identical(a: MediaItem, b: MediaItem): Boolean

    /** Reads nothing, for tests about something else. */
    object None : CopyReader {
        override suspend fun fingerprints(items: List<MediaItem>) = emptyMap<MediaKey, Fingerprint>()
        override suspend fun wholePrints(items: List<MediaItem>) = emptyMap<MediaKey, Fingerprint>()
        override suspend fun identical(a: MediaItem, b: MediaItem) = false
    }
}

/** Groups to leave alone, with the number of copies they had: the person keeps them all, or a full reading showed a difference. */
interface CopyStore {
    val accepted: Flow<Map<Fingerprint, Int>>
    suspend fun accept(groups: Map<Fingerprint, Int>)

    /** Remembers nothing, for tests about something else. */
    object None : CopyStore {
        override val accepted = flowOf(emptyMap<Fingerprint, Int>())
        override suspend fun accept(groups: Map<Fingerprint, Int>) = Unit
    }
}

/** The same file in several places. [items] starts with the one worth keeping. */
data class CopyGroup(val fingerprint: Fingerprint, val items: List<MediaItem>) {
    val extraBytes get() = items.drop(1).sumOf { it.sizeBytes }
}

/** Heaviest first. While [searching], more may come. */
data class CopiesFound(val groups: List<CopyGroup>, val searching: Boolean) {
    val extraCount = groups.sumOf { it.items.size - 1 }
    val extraBytes = groups.sumOf { it.extraBytes }
}

/** What the person decided for one group. Everything outside [kept] goes. */
data class CopyChoice(val group: CopyGroup, val kept: Set<MediaKey>) {
    init { require(group.items.any { it.key in kept }) { "One copy at least must stay" } }
}

/** [different]: files left alone, because reading them whole showed a difference or was not possible. */
data class CopiesSettled(val discarded: Int, val different: Int)

/**
 * Finds files present several times in the whole library, sorted or not.
 * Only files that weigh exactly the same are opened, and only a few parts of them. Those that still look alike are read whole before the
 * person sees them: a group on screen is certain.
 */
class Copies(
    private val library: MediaLibrary, private val triage: Triage, folders: Flow<Set<String>>, hung: Flow<List<MediaKey>>,
    private val reader: CopyReader, private val store: CopyStore,
    scope: CoroutineScope? = null,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    val found: Flow<CopiesFound> = combine(library.items, triage.overview, folders, hung, store.accepted) { items, overview, mine, wall, accepted ->
        val best = keepFirst(overview.verdicts, mine, wall.toSet())
        sameSize(items.filter { overview.verdicts[it.key] != Verdict.Discard }).map { it.sortedWith(best) } to accepted
    }.distinctUntilChanged().transformLatest { (sameSize, accepted) ->
        val groups = mutableListOf<CopyGroup>()
        val parts = sameSize.parts()
        for ((i, part) in parts.withIndex()) {
            val prints = reader.fingerprints(part.flatten())
            fun alike(files: List<MediaItem>) = files.filter { it.key in prints }.groupBy { prints.getValue(it.key) }
                .filter { (print, copies) -> copies.size > maxOf(1, accepted[print] ?: 1) }.toList()
            val toRead = part.flatMap(::alike).chunked(READ_WHOLE)
            for ((j, some) in toRead.withIndex()) {
                val whole = reader.wholePrints(some.flatMap { it.second })
                for ((print, files) in some) groups += certain(print, files, whole)
                if (j < toRead.lastIndex) emit(CopiesFound(groups.sortedByDescending { it.extraBytes }, searching = true))
            }
            emit(CopiesFound(groups.sortedByDescending { it.extraBytes }, searching = i < parts.lastIndex))
        }
        if (parts.isEmpty()) emit(CopiesFound(emptyList(), searching = false))
    }.flowOn(Dispatchers.Default).sharedIn(scope)

    /**
     * Marks the copies the person does not keep. Each one is compared whole with a copy that stays, right now: what was seen earlier is
     * not proof enough. Nothing leaves the phone before the review screen.
     *
     * Saving means reading the whole library again, so what was compared is saved every second and not copy by copy. Stopping halfway
     * saves it too, and leaves the other copies for the next time.
     */
    suspend fun settle(choices: List<CopyChoice>, onProgress: (done: Int) -> Unit = {}): CopiesSettled {
        store.accept(choices.filter { it.kept.size > 1 }.associate { it.group.fingerprint to it.kept.size })
        val verdicts = triage.overview.first().verdicts
        val staying = LinkedHashSet<MediaItem>()
        val leaving = mutableListOf<MediaItem>()
        var saved = clock.markNow()
        suspend fun save() {
            // What stays goes first: a photo already decided is never without its decision.
            if (staying.isNotEmpty()) triage.decide(staying, Verdict.Keep)
            if (leaving.isNotEmpty()) triage.decide(leaving, Verdict.Discard)
            staying.clear()
            leaving.clear()
            saved = clock.markNow()
        }
        var done = 0
        var discarded = 0
        try {
            for ((group, kept) in choices) {
                val reference = group.items.first { it.key in kept }
                for (copy in group.items) {
                    if (copy.key in kept) continue
                    if (reader.identical(reference, copy)) {
                        // The one that stays takes over what was decided about the photo.
                        if (verdicts[copy.key] == Verdict.Keep && verdicts[reference.key] == null) staying += reference
                        leaving += copy
                        discarded++
                    } else store.accept(mapOf(group.fingerprint to group.items.size))
                    if (saved.elapsedNow() >= SAVE_EVERY) save()
                    onProgress(++done)
                }
            }
        } finally {
            withContext(NonCancellable) { save() }
        }
        return CopiesSettled(discarded, done - discarded)
    }
}

private val SAVE_EVERY = 1.seconds

/** Files that could be the same, by size. */
internal fun sameSize(items: List<MediaItem>): List<List<MediaItem>> =
    items.filter { it.sizeBytes > 0 }.groupBy { it.sizeBytes }.values.filter { it.size > 1 }.sortedByDescending { it.first().sizeBytes }

/** Groups read whole at once, which can take seconds for videos. */
private const val READ_WHOLE = 8

/** Splits files that looked alike by what they hold. A file that could not be read whole is left out. */
private fun certain(print: Fingerprint, files: List<MediaItem>, whole: Map<MediaKey, Fingerprint>): List<CopyGroup> {
    val same = files.filter { it.key in whole }.groupBy { whole.getValue(it.key) }
    return same.filterValues { it.size > 1 }.map { (content, copies) -> CopyGroup(if (same.size == 1) print else content, copies) }
}

/** Read by parts, so that the first results show early. */
private fun List<List<MediaItem>>.parts(): List<List<List<MediaItem>>> = chunked(100)

/**
 * The copy worth keeping comes first: one on the wall, then in a folder of the person, then from the camera. One shown by another app
 * comes last, as that app may delete it. Between equals, the first to arrive.
 */
internal fun keepFirst(verdicts: Map<MediaKey, Verdict>, mine: Set<String>, wall: Set<MediaKey>): Comparator<MediaItem> {
    val chosen = mine.mapTo(HashSet(), ::folderId)
    return compareByDescending<MediaItem> { it.key in wall }
        .thenByDescending { folderId(it.folder) in chosen }
        .thenByDescending { isCamera(it.folder) }
        .thenBy { belongsToAnApp(it.folder) }
        .thenByDescending { verdicts[it.key] == Verdict.Keep }
        .thenBy { it.takenAt }.thenBy { it.addedAt }.thenBy { it.id }
}
