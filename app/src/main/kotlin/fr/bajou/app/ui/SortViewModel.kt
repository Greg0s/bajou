package fr.bajou.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.RoomState
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.SortModeStore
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
    /** The whole lot at a glance. */
    data class Grid(
        val files: List<MediaItem>, val marked: Set<MediaKey>,
        /** Not decided yet: kept all at once at the end. */
        val rest: List<MediaItem>,
        /** Where sorting one by one stopped. */
        val startAt: Int = 0,
    ) : SortState
    data class Sorting(
        val item: MediaItem, val left: Int, val total: Int, val canUndo: Boolean,
        /** The next ones, read ahead: the first already lies under the photo being decided. */
        val upcoming: List<MediaItem> = emptyList(),
    ) : SortState
    data class Finished(
        val keptIds: List<Long>, val discarded: Int, val canUndo: Boolean,
        /** The room when the sitting started, then now: the screen shows it changing from one to the other. */
        val before: RoomState, val after: RoomState, val wall: List<MediaItem> = emptyList(),
        val fromGrid: Boolean = false,
    ) : SortState {
        val kept get() = keptIds.size
    }
}

/** What the person can do while sorting. */
interface SortActions {
    fun decide(item: MediaItem, verdict: Verdict)
    fun undo()
    fun mark(item: MediaItem, discard: Boolean)
    fun keepRest()
    fun show(mode: SortMode)
}

class SortViewModel(private val triage: Triage, wall: Wall, private val modes: SortModeStore, lot: LotId) : ViewModel(), SortActions {
    private data class Sitting(
        val session: SortSession,
        /** What was touched in the grid shows at once: saving and reading a large library again takes a moment. */
        val touched: Map<MediaKey, Verdict> = emptyMap(),
        /** What the end of the grid kept in one go. Null until then. */
        val keptAtOnce: List<MediaKey>? = null,
    )

    private lateinit var before: RoomState
    private val sitting = MutableStateFlow<Sitting?>(null)

    val state = combine(triage.overview, sitting, wall.photos, modes.mode) { overview, sitting, photos, mode ->
        if (sitting == null) return@combine SortState.Loading
        val session = sitting.session
        val left = session.left(overview)
        val files = if (mode == SortMode.Grid && (sitting.keptAtOnce == null || left.isNotEmpty())) session.present(overview) else emptyList()
        when {
            files.isNotEmpty() -> SortState.Grid(
                files, files.map { it.key }.filterTo(HashSet()) { (sitting.touched[it] ?: overview.verdicts[it]) == Verdict.Discard },
                left.filter { it.key !in sitting.touched }, if (left.isEmpty()) 0 else files.indexOf(left[0]),
            )
            left.isEmpty() -> SortState.Finished(
                session.history.filter { overview.verdicts[it] == Verdict.Keep }.map { it.id }, session.count(overview, Verdict.Discard),
                session.history.isNotEmpty(), before, overview.room, photos, fromGrid = sitting.keptAtOnce != null,
            )
            else -> SortState.Sorting(left[0], left.size, session.queue.size, session.history.isNotEmpty(), left.drop(1).take(2))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SortState.Loading)

    init {
        viewModelScope.launch {
            val overview = triage.overview.first()
            before = overview.room
            sitting.value = Sitting(SortSession(overview.lot(lot)?.items.orEmpty()))
        }
    }

    override fun decide(item: MediaItem, verdict: Verdict) {
        val now = sitting.value ?: return
        sitting.value = now.copy(session = now.session.decided(item.key) ?: return, touched = now.touched - item.key)
        saveForSure { triage.decide(item, verdict) }
    }

    /** Takes back the last file, or everything that the end of the grid had kept at once. */
    override fun undo() {
        val now = sitting.value ?: return
        val taken = now.keptAtOnce ?: listOfNotNull(now.session.history.lastOrNull())
        sitting.value = Sitting(now.session.undone(taken), now.touched - taken.toSet())
        if (taken.isNotEmpty()) saveForSure { triage.undo(taken) }
    }

    /** A file touched twice was looked at: it is kept, like the others. */
    override fun mark(item: MediaItem, discard: Boolean) {
        val now = sitting.value ?: return
        if (now.keptAtOnce != null) return
        val verdict = if (discard) Verdict.Discard else Verdict.Keep
        sitting.value = now.copy(session = now.session.changed(listOf(item.key)), touched = now.touched + (item.key to verdict))
        saveForSure { triage.decide(item, verdict) }
    }

    override fun keepRest() {
        val rest = (state.value as? SortState.Grid)?.rest ?: return
        val now = sitting.value ?: return
        // A second tap while the first one is being saved changes nothing.
        if (now.keptAtOnce != null) return
        // The state can be a moment late on the last touch.
        val kept = rest.filter { it.key !in now.touched }
        val keys = kept.map { it.key }
        sitting.value = now.copy(session = now.session.changed(keys), keptAtOnce = keys)
        if (kept.isNotEmpty()) saveForSure { triage.decide(kept, Verdict.Keep) }
    }

    override fun show(mode: SortMode) = saveForSure { modes.save(mode) }
}
