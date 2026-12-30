package fr.bajou.core.choose

import fr.bajou.core.media.MediaKey

/** One sitting through the series. [done] allows unlimited undo. */
data class ChoiceSession(val current: Series? = null, val done: List<Done> = emptyList()) {

    /** A series already seen, with the photos kept, or null if it was left for later. */
    data class Done(val series: Series, val kept: Set<MediaKey>?)

    val position get() = done.size + 1

    /** Shows the next series if none is on screen. The current one never changes under the person's finger. */
    fun advanced(found: List<Series>): ChoiceSession = if (current != null) this else copy(current = left(found).firstOrNull())

    /** Null when [series] is no longer on screen: a double tap must not count twice. */
    fun finished(series: Series, kept: Set<MediaKey>?): ChoiceSession? =
        if (series != current) null else ChoiceSession(null, done + Done(series, kept))

    fun undone(): ChoiceSession = if (done.isEmpty()) this else ChoiceSession(done.last().series, done.dropLast(1))

    fun total(found: List<Series>): Int = done.size + (setOfNotNull(current) + left(found)).distinctBy { it.keys.first() }.size

    /** The series after the current one, to prepare it in advance. */
    fun next(found: List<Series>): Series? = left(found).firstOrNull { current == null || it.keys.none(current.keys::contains) }

    private fun left(found: List<Series>): List<Series> {
        val seen = done.flatMapTo(HashSet()) { it.series.keys }
        return found.filter { series -> series.keys.none(seen::contains) }
    }
}
