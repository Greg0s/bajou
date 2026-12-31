package fr.bajou.core.triage

import fr.bajou.core.testing.photo
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class SortSessionTest {
    private val a = photo(1)
    private val b = photo(2)
    private val c = photo(3)
    private fun state(items: List<fr.bajou.core.media.MediaItem>, vararg verdicts: Pair<fr.bajou.core.media.MediaItem, Verdict>) =
        overview(items, TriageHistory(verdicts.associate { it.first.key to it.second }), ZoneOffset.UTC)

    @Test fun `goes through the queue, skipping files deleted elsewhere`() {
        val session = SortSession(listOf(a, b, c))
        assertEquals(a, session.current(state(listOf(a, b, c))))
        assertEquals(c, session.current(state(listOf(a, c), a to Verdict.Keep)))
        assertNull(session.current(state(listOf(a), a to Verdict.Keep)))
    }

    @Test fun `a new file does not join a session already started`() {
        assertNull(SortSession(listOf(a)).current(state(listOf(a, b), a to Verdict.Keep)))
    }

    @Test fun `the grid keeps what is sorted, and drops what left the phone`() {
        val session = SortSession(listOf(a, b, c)).changed(listOf(a.key)).changed(listOf(b.key)).changed(listOf(a.key))
        val now = state(listOf(a, b), a to Verdict.Discard)
        assertEquals(listOf(a, b), session.present(now))
        assertEquals(listOf(b), session.left(now))
        assertEquals("each file once, the last changed at the end", listOf(b.key, a.key), session.history)
        assertEquals(listOf(b.key), session.undone(listOf(a.key)).history)
    }

    @Test fun `a double tap counts once`() {
        val once = SortSession(listOf(a, b)).decided(a.key)!!
        assertNull(once.decided(a.key))
        assertEquals(1, once.count(state(listOf(a, b), a to Verdict.Discard), Verdict.Discard))
        assertEquals(emptyList<Any>(), once.undone().history)
    }
}
