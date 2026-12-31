package fr.bajou.core.triage

import fr.bajou.core.media.MediaKey
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow

enum class Verdict { Keep, Discard }

/** What the person has decided so far. [sortedMonths] keeps the months that were fully sorted at least once. */
data class TriageHistory(
    val verdicts: Map<MediaKey, Verdict> = emptyMap(),
    val sortedMonths: Set<YearMonth> = emptySet(),
)

/** Remembers decisions on the device. A decision alone never touches a file. */
interface DecisionStore {
    val history: Flow<TriageHistory>

    /** Saves the same decision for all [keys], together with the months they finish sorting, each with the file that finished it. All is saved or nothing. */
    suspend fun decide(keys: Collection<MediaKey>, verdict: Verdict, completes: Map<YearMonth, MediaKey> = emptyMap())
    suspend fun decide(key: MediaKey, verdict: Verdict, completes: YearMonth?) = decide(listOf(key), verdict, if (completes == null) emptyMap() else mapOf(completes to key))

    /** Removes decisions, and the months that these decisions had finished. */
    suspend fun undo(keys: Collection<MediaKey>)
    suspend fun undo(key: MediaKey) = undo(listOf(key))

    /** Brings back decisions and sorted months saved elsewhere, all or nothing. Undoing one of the decisions does not reopen a month. */
    suspend fun restore(verdicts: Map<MediaKey, Verdict>, months: Set<YearMonth>)

    /** Drops decisions about files that left the library. Sorted months stay sorted. */
    suspend fun forget(keys: Set<MediaKey>)
}
