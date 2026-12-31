package fr.bajou.core.triage

import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class TriageTest {
    private val august = YearMonth.of(2026, 8)
    private val a = photo(1)
    private val b = photo(2)
    private val library = FakeMediaLibrary(a, b)
    private val triage = Triage(library, FakeDecisionStore()) { ZoneOffset.UTC }
    private suspend fun state() = triage.overview.first()

    @Test fun `a month is sorted once its last file is decided`() = runTest {
        triage.decide(a, Verdict.Keep)
        assertEquals(emptyList<YearMonth>(), state().sortedMonths)
        triage.decide(b, Verdict.Discard)
        assertEquals(listOf(august), state().sortedMonths)
        assertEquals(listOf(b), state().toDiscard)
    }

    @Test fun `keeping several files at once finishes each of their months, and undoing opens them again`() = runTest {
        val july = photo(3, "2026-07-02")
        val june = List(2) { photo(4L + it, "2026-06-02") }
        library.add(july)
        june.forEach { library.add(it) }
        triage.decide(a, Verdict.Discard)
        triage.decide(listOf(b, july, june[0]), Verdict.Keep)
        assertEquals("one file of June is left", listOf(august, YearMonth.of(2026, 7)), state().sortedMonths)
        assertEquals(listOf(june[1]), state().nextLot!!.items)
        triage.undo(listOf(b.key, july.key, june[0].key))
        assertEquals(emptyList<YearMonth>(), state().sortedMonths)
        assertEquals("the other decision stays", mapOf(a.key to Verdict.Discard), state().verdicts)
    }

    @Test fun `two decisions at the same time still finish the month`() = runTest {
        launch { triage.decide(a, Verdict.Keep) }
        launch { triage.decide(b, Verdict.Keep) }.join()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(august), state().sortedMonths)
    }

    @Test fun `a sorted month stays sorted when a file arrives later, and only that file comes back`() = runTest {
        triage.decide(a, Verdict.Keep); triage.decide(b, Verdict.Keep)
        val late = photo(3)
        library.add(late)
        assertEquals(listOf(august), state().sortedMonths)
        assertEquals(listOf(late), state().nextLot!!.items)
        triage.decide(late, Verdict.Keep)
        triage.undo(late.key)
        assertEquals("undoing the late file does not unsort the month", listOf(august), state().sortedMonths)
    }

    @Test fun `undo reopens the month the decision had finished`() = runTest {
        triage.decide(a, Verdict.Keep); triage.decide(b, Verdict.Discard)
        triage.undo(b.key)
        assertEquals(emptyList<YearMonth>(), state().sortedMonths)
        assertEquals(emptyList<Any>(), state().toDiscard)
        assertEquals(listOf(b), state().nextLot!!.items)
    }

    @Test fun `only files that really left are settled`() = runTest {
        triage.decide(a, Verdict.Discard); triage.decide(b, Verdict.Discard)
        library.remove(a)
        assertEquals(1, triage.settleTrashed(setOf(a.key, b.key)).size)
        assertEquals(listOf(b), state().toDiscard)
        assertEquals(listOf(august), state().sortedMonths)
        library.add(a)
        assertEquals("a file restored from the trash has to be sorted again", listOf(a), state().nextLot!!.items)
    }

    @Test fun `a trashed file does not come back to sort when Android announces nothing`() = runTest {
        triage.decide(a, Verdict.Discard); triage.decide(b, Verdict.Keep)
        library.announces = false
        library.remove(a)
        assertEquals(1, triage.settleTrashed(setOf(a.key)).size)
        assertEquals(emptyList<Lot>(), state().lots)
        assertEquals(1, state().itemCount)
    }

    @Test fun `screens that watch at the same time share one computation`() = runBlocking {
        val store = FakeDecisionStore()
        val shared = CoroutineScope(Dispatchers.Default)
        val triage = Triage(library, store, shared) { ZoneOffset.UTC }
        val screens = List(3) { launch { triage.overview.collect {} } }
        withTimeout(10_000) { store.history.subscriptionCount.first { it > 0 } }
        assertEquals(2, withTimeout(10_000) { triage.overview.first() }.pendingCount)
        assertEquals(1, store.history.subscriptionCount.value)
        assertEquals(1, library.items.subscriptionCount.value)
        screens.forEach { it.cancel() }
        shared.cancel()
    }
}
