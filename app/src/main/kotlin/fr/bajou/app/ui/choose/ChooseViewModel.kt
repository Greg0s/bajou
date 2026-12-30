package fr.bajou.app.ui.choose

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.core.choose.ChoiceSession
import fr.bajou.core.choose.Comparison
import fr.bajou.core.choose.Person
import fr.bajou.core.choose.Series
import fr.bajou.core.choose.SimilarPhotos
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.triage.RoomState
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.Wall
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface ChooseState {
    data object Loading : ChooseState

    data class Choosing(
        val pick: Pick,
        /** Null while the faces are being compared. */
        val people: List<Person>?,
        val position: Int,
        val total: Int,
        val canUndo: Boolean,
    ) : ChooseState

    /** [later]: series left aside. */
    data class Finished(
        val kept: Int, val discarded: Int, val later: Int, val canUndo: Boolean,
        val room: RoomState, val wall: List<MediaItem> = emptyList(),
    ) : ChooseState
}

/** What the person has touched so far on one series. */
data class Pick(
    val series: Series,
    val kept: Set<MediaKey> = emptySet(),
    /** The photo shown whole above a group. */
    val shown: Int = 0,
    /** Until a first touch, "discard all" is not offered: arriving on a series must never suggest it. */
    val touched: Boolean = false,
)

class ChooseViewModel(private val triage: Triage, wall: Wall, private val similar: SimilarPhotos) : ViewModel() {
    private val found = similar.found.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val session = MutableStateFlow(ChoiceSession())
    private val pick = MutableStateFlow<Pick?>(null)
    private val comparison = MutableStateFlow<Comparison?>(null)

    /** The latest comparisons, with the one prepared for the next series. */
    private val prepared = LinkedHashMap<Series, Deferred<Comparison>>()

    /** Verdicts of a series are saved together: an "undo" tapped right after waits for them. */
    private val writes = Mutex()

    private val room = combine(triage.overview, wall.photos) { overview, photos -> overview.room to photos }

    val state = combine(found, session, pick, comparison, room) { found, session, pick, comparison, (room, photos) ->
        val series = session.current
        when {
            found == null -> ChooseState.Loading
            series != null -> ChooseState.Choosing(
                pick?.takeIf { it.series == series } ?: Pick(series), comparison?.takeIf { it.series == series }?.people,
                session.position, session.total(found.series), session.done.isNotEmpty(),
            )
            found.searching || session.advanced(found.series).current != null -> ChooseState.Loading
            else -> {
                val decided = session.done.filter { it.kept != null }
                val kept = decided.sumOf { it.kept!!.size }
                ChooseState.Finished(
                    kept, decided.sumOf { it.series.photos.size } - kept, session.done.size - decided.size, session.done.isNotEmpty(), room, photos,
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChooseState.Loading)

    init {
        viewModelScope.launch {
            combine(found.filterNotNull(), session) { found, _ -> found }.collect { now -> session.update { it.advanced(now.series) } }
        }
        viewModelScope.launch {
            session.map { it.current }.distinctUntilChanged().collectLatest { series ->
                if (series == null) return@collectLatest
                comparison.value = compared(series).await()
                // Ready before the person gets there.
                found.value?.let { session.value.next(it.series) }?.let(::compared)
            }
        }
    }

    private fun compared(series: Series): Deferred<Comparison> {
        val ready = prepared.remove(series) ?: viewModelScope.async { similar.compare(series) }
        prepared[series] = ready
        while (prepared.size > 4) prepared.remove(prepared.keys.first())
        return ready
    }

    fun toggle(photo: Int) {
        val series = session.value.current ?: return
        val now = pick.value?.takeIf { it.series == series } ?: Pick(series)
        val key = series.photos[photo].key
        pick.value = now.copy(kept = if (key in now.kept) now.kept - key else now.kept + key, shown = photo, touched = true)
    }

    /** Keeps the photos touched and discards the others. Nothing leaves the phone before the review screen. */
    fun confirm(pick: Pick) {
        if (!pick.touched) return
        session.value = session.value.finished(pick.series, pick.kept) ?: return
        save { for (photo in pick.series.photos) triage.decide(photo, if (photo.key in pick.kept) Verdict.Keep else Verdict.Discard) }
    }

    fun later(series: Series) { session.value = session.value.finished(series, null) ?: return }

    fun undo() {
        val last = session.value.done.lastOrNull() ?: return
        pick.value = Pick(last.series, last.kept.orEmpty(), touched = last.kept != null)
        session.value = session.value.undone()
        if (last.kept != null) save { for (key in last.series.keys) triage.undo(key) }
    }

    /** A choice already shown to the person is saved even if they leave the screen at once. */
    private fun save(action: suspend () -> Unit) { viewModelScope.launch { withContext(NonCancellable) { writes.withLock { action() } } } }
}
