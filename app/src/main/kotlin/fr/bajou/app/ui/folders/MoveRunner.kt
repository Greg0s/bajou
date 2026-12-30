package fr.bajou.app.ui.folders

import fr.bajou.core.folders.Filing
import fr.bajou.core.folders.Move
import fr.bajou.core.media.MediaItem
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface MoveState {
    data object Idle : MoveState
    data class Moving(val done: Int, val total: Int) : MoveState
    data class Done(val moved: Int, val failed: Int) : MoveState
}

/** Moves files once Android has asked the person. Shared by the screens that put files in folders. */
class MoveRunner(private val filing: Filing, private val scope: CoroutineScope) {
    private val current = MutableStateFlow<MoveState>(MoveState.Idle)
    val state = current.asStateFlow()
    private var requested = emptyList<Move>()

    /** The files to ask Android about now, none during a move. Beyond the system limit, the others wait for another round. */
    fun request(moves: List<Move>): List<MediaItem> {
        if (current.value is MoveState.Moving) return emptyList()
        requested = moves.take(MediaRequests.MAX_ITEMS)
        return requested.map { it.item }
    }

    fun answered(accepted: Boolean) {
        val moves = requested
        requested = emptyList()
        if (!accepted || moves.isEmpty()) return
        current.value = MoveState.Moving(0, moves.size)
        scope.launch {
            val moved = filing.move(moves) { current.value = MoveState.Moving(it, moves.size) }
            current.value = MoveState.Done(moved, moves.size - moved)
        }
    }
}
