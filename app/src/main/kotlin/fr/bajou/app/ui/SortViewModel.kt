package fr.bajou.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.RoomState
import fr.bajou.core.triage.SortSession
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.Wall
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SortState {
    data object Loading : SortState
    data class Sorting(
        val item: MediaItem, val position: Int, val total: Int, val canUndo: Boolean,
        /** The next ones, read ahead: the first already lies under the photo being decided. */
        val upcoming: List<MediaItem> = emptyList(),
    ) : SortState
    data class Finished(
        val keptIds: List<Long>, val discarded: Int, val canUndo: Boolean,
        /** The room when the sitting started, then now: the screen shows it changing from one to the other. */
        val before: RoomState, val after: RoomState, val wall: List<MediaItem> = emptyList(),
    ) : SortState {
        val kept get() = keptIds.size
    }
}

class SortViewModel(private val triage: Triage, wall: Wall, lot: LotId) : ViewModel() {
    private lateinit var before: RoomState
    private val session = MutableStateFlow<SortSession?>(null)

    val state = combine(triage.overview, session, wall.photos) { overview, session, photos ->
        if (session == null) return@combine SortState.Loading
        val item = session.current(overview)
        val canUndo = session.history.isNotEmpty()
        if (item == null) SortState.Finished(session.history.filter { overview.verdicts[it] == Verdict.Keep }.map { it.id }, session.count(overview, Verdict.Discard), canUndo, before, overview.room, photos)
        else session.queue.indexOf(item).let { SortState.Sorting(item, it + 1, session.queue.size, canUndo, session.queue.drop(it + 1).take(2)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SortState.Loading)

    init {
        viewModelScope.launch {
            val overview = triage.overview.first()
            before = overview.room
            session.value = SortSession(overview.lot(lot)?.items.orEmpty())
        }
    }

    fun decide(item: MediaItem, verdict: Verdict) {
        session.value = session.value?.decided(item.key) ?: return
        saveForSure { triage.decide(item, verdict) }
    }

    fun undo() {
        val last = session.value?.history?.lastOrNull() ?: return
        session.value = session.value?.undone()
        saveForSure { triage.undo(last) }
    }
}
