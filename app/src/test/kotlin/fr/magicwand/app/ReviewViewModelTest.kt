package fr.magicwand.app

import fr.magicwand.app.ui.ReviewViewModel
import fr.magicwand.core.testing.FakeDecisionStore
import fr.magicwand.core.testing.FakeMediaLibrary
import fr.magicwand.core.testing.photo
import fr.magicwand.core.triage.Triage
import fr.magicwand.core.triage.Verdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelTest {
    private val a = photo(1)
    private val b = photo(2)
    private val c = photo(3)
    private val library = FakeMediaLibrary(a, b, c)
    private val store = FakeDecisionStore()

    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun review(test: suspend (ReviewViewModel) -> Unit) = runBlocking {
        for (item in listOf(a, b)) store.decide(item.key, Verdict.Discard, null)
        store.decide(c.key, Verdict.Keep, null)
        val model = ReviewViewModel(Triage(library, store))
        withTimeout(5_000) { model.state.first { it?.rows?.size == 2 }; test(model) }
    }

    @Test fun onlyFilesThatReallyLeftAreCountedAsTrashed() = review { model ->
        assertEquals(setOf(a, b), model.requestTrash().toSet())
        library.remove(a)
        model.trashAnswered()
        val after = model.state.first { it!!.trashed > 0 && it.rows.size == 1 }!!
        assertEquals(1, after.trashed)
        assertEquals(listOf(b), after.toDiscard)
        assertFalse(after.done)
    }

    @Test fun refusingTheSystemRequestChangesNothing() = review { model ->
        model.requestTrash()
        model.trashAnswered()
        assertEquals(2, model.state.first()!!.toDiscard.size)
        assertEquals(Verdict.Discard, store.history.value.verdicts[a.key])
    }

    @Test fun aFileTakenBackIsNotSentToTheTrash() = review { model ->
        model.toggle(model.state.value!!.rows.first { it.item == a })
        model.state.first { it!!.toDiscard == listOf(b) }
        assertEquals(listOf(b), model.requestTrash())
        library.remove(b)
        model.trashAnswered()
        assertTrue(model.state.first { it!!.trashed == 1 && it.toDiscard.isEmpty() }!!.done)
    }
}
