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

    /** Saves a decision, together with the month it finishes sorting, if any. Both are saved or neither. */
    suspend fun decide(key: MediaKey, verdict: Verdict, completes: YearMonth?)

    /** Removes a decision, and the month that this decision had finished. */
    suspend fun undo(key: MediaKey)

    /** Brings back decisions and sorted months saved elsewhere, all or nothing. Undoing one of the decisions does not reopen a month. */
    suspend fun restore(verdicts: Map<MediaKey, Verdict>, months: Set<YearMonth>)

    /** Drops decisions about files that left the library. Sorted months stay sorted. */
    suspend fun forget(keys: Set<MediaKey>)
}
