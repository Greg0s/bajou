package fr.bajou.app.ui.folders

import fr.bajou.core.folders.Filing
import fr.bajou.core.media.MediaItem
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

sealed interface TrashState {
    data object Idle : TrashState
    data object Working : TrashState

    /** [folderGone] when a whole folder was asked for and nothing is left of it. */
    data class Done(val trashed: Int, val failed: Int, val folderGone: Boolean) : TrashState
}

/** Sends files to the system trash. Android limits how many it can be asked about, so a large folder takes several questions. */
class TrashRunner(private val filing: Filing, private val scope: CoroutineScope) {
    private val current = MutableStateFlow<TrashState>(TrashState.Idle)
    val state = current.asStateFlow()
    private val toAsk = Channel<List<MediaItem>>(Channel.UNLIMITED)

    /** The files to ask Android about, one question after the other. */
    val questions = toAsk.receiveAsFlow()

    private var folder: String? = null
    private var asked = emptyList<MediaItem>()
    private var waiting = emptyList<MediaItem>()
    private var trashed = 0
    private var failed = 0

    /** [folder] is the place to remove from the person's folders once it is empty, or null for a few chosen files. */
    fun start(items: List<MediaItem>, folder: String? = null) {
        if (items.isEmpty() || current.value == TrashState.Working) return
        this.folder = folder
        waiting = items
        trashed = 0
        failed = 0
        current.value = TrashState.Working
        askNext()
    }

    fun clear() { if (current.value != TrashState.Working) current.value = TrashState.Idle }

    private fun askNext() {
        asked = waiting.take(MediaRequests.MAX_ITEMS)
        waiting = waiting.drop(asked.size)
        toAsk.trySend(asked)
    }

    fun answered(accepted: Boolean) {
        val batch = asked
        asked = emptyList()
        if (batch.isEmpty()) return
        scope.launch {
            val gone = filing.settleTrashed(batch.mapTo(HashSet()) { it.key }).size
            trashed += gone
            if (accepted) failed += batch.size - gone
            if (accepted && gone > 0 && waiting.isNotEmpty()) return@launch askNext()
            val whole = accepted && failed == 0 && waiting.isEmpty()
            val folderGone = whole && folder?.let { filing.releaseIfEmpty(it) } == true
            current.value = if (trashed + failed == 0) TrashState.Idle else TrashState.Done(trashed, failed, folderGone)
        }
    }
}
