package fr.bajou.core.triage

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.sharedIn
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Sorting, from the person's choices to the state of the phone. Nothing here can modify or delete a file. */
class Triage(
    private val library: MediaLibrary,
    private val store: DecisionStore,
    /** Where [overview] is computed once for everyone who watches it. Without it, each one computes its own. */
    scope: CoroutineScope? = null,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    /** Decisions run one at a time: two at once could both miss that they finish a month. */
    private val writes = Mutex()

    val overview: Flow<Overview> =
        combine(library.items, store.history) { items, history -> overview(items, history, zone()) }.flowOn(Dispatchers.Default).sharedIn(scope)

    suspend fun decide(item: MediaItem, verdict: Verdict) = decide(listOf(item), verdict)

    /** One decision for many files, saved at once: a month kept in one tap must not write hundreds of times. */
    suspend fun decide(items: Collection<MediaItem>, verdict: Verdict) = writes.withLock {
        // The decisions are read again: the shared overview can be a moment late, and would miss that a month is finished.
        val completes = withContext(Dispatchers.Default) { monthsCompletedBy(items, library.items.first(), store.history.first(), zone()) }
        store.decide(items.map { it.key }, verdict, completes)
    }

    suspend fun undo(key: MediaKey) = undo(listOf(key))
    suspend fun undo(keys: Collection<MediaKey>) = writes.withLock { store.undo(keys) }

    suspend fun restore(verdicts: Map<MediaKey, Verdict>, months: Set<YearMonth>) = writes.withLock { store.restore(verdicts, months) }

    /** For files that are no longer under [keys], such as a renamed one. */
    suspend fun forget(keys: Set<MediaKey>) = writes.withLock { store.forget(keys) }

    /**
     * Call once Android has answered a trash request. The library is read again instead of trusting the answer:
     * only the decisions of files that really left are dropped. Returns the ones that left.
     */
    suspend fun settleTrashed(requested: Set<MediaKey>): Set<MediaKey> = writes.withLock {
        val gone = requested - library.stillPresent(requested)
        // The list must lose the files before their decisions go, or they would come back as files to sort.
        library.refresh()
        withTimeoutOrNull(5_000) { library.items.first { items -> items.none { it.key in gone } } }
        store.forget(gone)
        gone
    }
}
