package fr.magicwand.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.magicwand.core.testing.FakeDecisionStore
import fr.magicwand.core.testing.photo
import fr.magicwand.core.triage.DecisionStore
import fr.magicwand.core.triage.TriageHistory
import fr.magicwand.core.triage.Verdict
import java.time.YearMonth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomDecisionStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val a = photo(1).key
    private val b = photo(2).key
    private val august = YearMonth.of(2026, 8)

    /** The same steps on the real store and on the fake used by every other test: the fake must not lie. */
    private fun both(steps: suspend (DecisionStore) -> Unit) = runBlocking {
        val room = RoomDecisionStore(context, name = null)
        val fake = FakeDecisionStore()
        steps(room); steps(fake)
        val result = room.history.first()
        assertEquals(fake.history.first(), result)
        room.close()
        result
    }

    @Test fun savesAndReplacesDecisions() {
        val history = both { it.decide(a, Verdict.Discard, null); it.decide(a, Verdict.Keep, null); it.decide(b, Verdict.Discard, august) }
        assertEquals(TriageHistory(mapOf(a to Verdict.Keep, b to Verdict.Discard), setOf(august)), history)
    }

    @Test fun undoReopensOnlyTheMonthItFinished() {
        val history = both {
            it.decide(a, Verdict.Keep, august)
            it.decide(b, Verdict.Keep, august) // Arrived once the month was sorted.
            it.undo(b)
        }
        assertEquals(TriageHistory(mapOf(a to Verdict.Keep), setOf(august)), history)
        assertEquals(TriageHistory(), both { it.decide(a, Verdict.Keep, august); it.undo(a) })
    }

    @Test fun forgettingKeepsSortedMonths() {
        val history = both { it.decide(a, Verdict.Discard, august); it.forget(setOf(a)) }
        assertEquals(TriageHistory(sortedMonths = setOf(august)), history)
    }

    @Test fun decisionsSurviveARestart() = runBlocking {
        RoomDecisionStore(context).run { decide(a, Verdict.Discard, august); close() }
        val reopened = RoomDecisionStore(context)
        assertEquals(TriageHistory(mapOf(a to Verdict.Discard), setOf(august)), reopened.history.first())
        reopened.close()
    }
}
