package fr.bajou.app.ui.choose

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.core.copies.Copies
import fr.bajou.core.copies.CopiesSettled
import fr.bajou.core.copies.CopyChoice
import fr.bajou.core.copies.Fingerprint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * [series]: near-identical photos to choose from next. [compared]: copies read whole so far, once the person has confirmed.
 * [settled]: how that ended.
 */
data class CopiesState(
    val choices: List<CopyChoice>, val searching: Boolean, val series: Int, val compared: Int? = null, val settled: CopiesSettled? = null,
) {
    val leaving = choices.flatMap { choice -> choice.group.items.filter { it.key !in choice.kept } }
    val leavingBytes = leaving.sumOf { it.sizeBytes }
}

class CopiesViewModel(private val copies: Copies, series: Flow<Int>) : ViewModel() {
    /** What the person changed. Everywhere else, the first copy stays. */
    private val changed = MutableStateFlow(emptyMap<Fingerprint, Set<MediaKey>>())

    /** The list stays still while its copies are compared and leave one by one. */
    private data class Work(val choices: List<CopyChoice>, val compared: Int?, val settled: CopiesSettled? = null)
    private val work = MutableStateFlow<Work?>(null)

    /** Null until there is something to show, or nothing to find. */
    val state = combine(copies.found.filter { it.groups.isNotEmpty() || !it.searching }, changed, series.onStart { emit(0) }, work) { found, changed, series, work ->
        val choices = work?.choices ?: found.groups.map { group ->
            // A copy that left since does not count.
            val kept = changed[group.fingerprint]?.filterTo(HashSet()) { key -> group.items.any { it.key == key } }.orEmpty()
            CopyChoice(group, kept.ifEmpty { setOf(group.items.first().key) })
        }
        CopiesState(choices, found.searching && work == null, series, work?.compared, work?.settled)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The last copy kept cannot be given up. */
    fun toggle(choice: CopyChoice, copy: MediaItem) {
        val kept = if (copy.key in choice.kept) choice.kept - copy.key else choice.kept + copy.key
        if (kept.isNotEmpty() && work.value == null) changed.update { it + (choice.group.fingerprint to kept) }
    }

    fun confirm() {
        val choices = state.value?.takeIf { !it.searching }?.choices ?: return
        if (work.value != null) return
        work.value = Work(choices, 0)
        // Leaving the screen stops it: each copy is settled on its own, and the others wait for the next time.
        viewModelScope.launch {
            val settled = copies.settle(choices) { done -> work.value = Work(choices, done) }
            work.value = Work(emptyList(), null, settled)
        }
    }
}
