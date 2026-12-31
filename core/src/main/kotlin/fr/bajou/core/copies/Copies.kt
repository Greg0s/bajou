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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest

/** Reads files to compare them. Never writes. */
interface CopyReader {
    /** The files that could be read. Those already read and not changed since are remembered. */
    suspend fun fingerprints(items: List<MediaItem>): Map<MediaKey, Fingerprint>

    /** Whether both files are there and hold exactly the same bytes, read now. */
    suspend fun identical(a: MediaItem, b: MediaItem): Boolean

    /** Reads nothing, for tests about something else. */
    object None : CopyReader {
        override suspend fun fingerprints(items: List<MediaItem>) = emptyMap<MediaKey, Fingerprint>()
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
 * Only files that weigh exactly the same are opened, and only a few parts of them: a full reading waits until something is about to go.
 */
class Copies(
    private val library: MediaLibrary, private val triage: Triage, folders: Flow<Set<String>>, hung: Flow<List<MediaKey>>,
    private val reader: CopyReader, private val store: CopyStore,
    scope: CoroutineScope? = null,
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
            for (files in part) groups += files.filter { it.key in prints }.groupBy { prints.getValue(it.key) }
                .filter { (print, copies) -> copies.size > maxOf(1, accepted[print] ?: 1) }
                .map { (print, copies) -> CopyGroup(print, copies) }
            emit(CopiesFound(groups.sortedByDescending { it.extraBytes }, searching = i < parts.lastIndex))
        }
        if (parts.isEmpty()) emit(CopiesFound(emptyList(), searching = false))
    }.flowOn(Dispatchers.Default).sharedIn(scope)

    /**
     * Marks the copies the person does not keep. Each one is compared whole with a copy that stays, right now: what was seen earlier is
     * not proof enough. Nothing leaves the phone before the review screen.
     */
    suspend fun settle(choices: List<CopyChoice>, onProgress: (done: Int) -> Unit = {}): CopiesSettled {
        store.accept(choices.filter { it.kept.size > 1 }.associate { it.group.fingerprint to it.kept.size })
        val verdicts = triage.overview.first().verdicts
        var done = 0
        var discarded = 0
        for ((group, kept) in choices) {
            val (staying, leaving) = group.items.partition { it.key in kept }
            val reference = staying.first()
            for (copy in leaving) {
                if (reader.identical(reference, copy)) {
                    // The one that stays takes over what was decided about the photo.
                    if (verdicts[copy.key] == Verdict.Keep && verdicts[reference.key] == null) triage.decide(reference, Verdict.Keep)
                    triage.decide(copy, Verdict.Discard)
                    discarded++
                } else store.accept(mapOf(group.fingerprint to group.items.size))
                onProgress(++done)
            }
        }
        return CopiesSettled(discarded, done - discarded)
    }
}

/** Files that could be the same, by size. */
internal fun sameSize(items: List<MediaItem>): List<List<MediaItem>> =
    items.filter { it.sizeBytes > 0 }.groupBy { it.sizeBytes }.values.filter { it.size > 1 }.sortedByDescending { it.first().sizeBytes }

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
