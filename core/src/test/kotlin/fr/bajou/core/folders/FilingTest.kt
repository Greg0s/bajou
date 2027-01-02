package fr.bajou.core.folders

import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeFileMover
import fr.bajou.core.testing.FakeFolderStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class FilingTest {
    private val family = "Pictures/Famille/"
    private val a = photo(1)
    private val b = photo(2)
    private val library = FakeMediaLibrary(a, b)
    private val decisions = FakeDecisionStore()
    private val store = FakeFolderStore(family)
    private val triage = Triage(library, decisions) { ZoneOffset.UTC }
    private val mover = FakeFileMover(library)
    private val filing = Filing(library, decisions, store, triage, mover)
    private val verdicts get() = decisions.history.value.verdicts
    private suspend fun planned() = filing.folders.first().planned

    private suspend fun file(item: MediaItem, folder: String) { filing.plan(item, folder); triage.decide(item, Verdict.Keep) }

    @Test fun `planning moves nothing`() = runTest {
        file(a, family)
        assertEquals(mapOf(a.key to Verdict.Keep), verdicts)
        assertEquals(listOf(Move(a, family)), planned())
        assertEquals(listOf(a, b), library.items.value)
        filing.unplan(a.key)
        assertEquals(emptyList<Move>(), planned())
    }

    @Test fun `a planned file discarded at the review does not move`() = runTest {
        file(a, family)
        triage.decide(a, Verdict.Discard)
        assertEquals(emptyList<Move>(), planned())
    }

    @Test fun `moving settles the plan and finishes the month`() = runTest {
        file(a, family)
        assertEquals(2, filing.move(planned() + Move(b, family)))
        assertEquals(listOf(family, family), library.items.value.map { it.folder })
        assertEquals(emptyMap<Any, Any>(), store.plans.value)
        assertEquals(listOf(YearMonth.of(2026, 8)), triage.overview.first().sortedMonths)
        assertEquals(0, triage.overview.first().pendingCount)
    }

    @Test fun `a file copied to change folder keeps its decision and its plan`() = runTest {
        file(a, family)
        val new = a.copy(id = 10)
        library.add(new); library.remove(a)
        filing.follow(a.key, new)
        assertEquals(mapOf(new.key to Verdict.Keep), verdicts)
        assertEquals(mapOf(new.key to family), store.plans.value)
        filing.follow(b.key, photo(20))
        assertEquals("nothing was decided about it", setOf(new.key), verdicts.keys)
    }

    @Test fun `a refused file stays planned where it was`() = runTest {
        file(a, family); file(b, family)
        mover.refused = setOf(a)
        assertEquals(1, filing.move(planned()))
        assertEquals(listOf(Move(a, family)), planned())
    }

    @Test fun `a file renamed on arrival is still sorted`() = runTest {
        library.add(photo(9, folder = family).copy(name = a.name))
        file(a, family)
        filing.move(planned())
        val moved = library.items.value.first { it.id == a.id }
        assertEquals("PXL_1 (1).jpg", moved.name)
        assertEquals(mapOf(moved.key to Verdict.Keep), verdicts)
    }

    @Test fun `stopping halfway loses no file and no plan`() = runTest {
        file(a, family); file(b, family)
        val job = launch { filing.move(planned()) { throw CancellationException() } }
        job.join()
        assertEquals(setOf(family, b.folder), library.items.value.map { it.folder }.toSet())
        assertEquals(listOf(b), planned().map { it.item })
    }

    @Test fun `creating a folder that exists on the phone takes that one`() = runTest {
        library.add(photo(5, folder = "Pictures/voyages/"))
        assertEquals("Pictures/voyages/", filing.create("Voyages"))
        assertEquals(family, filing.create("FAMILLE"))
        assertNull(filing.create("a/b"))
        assertEquals(setOf(family, "Pictures/voyages/"), store.folders.value)
    }

    @Test fun `releasing a folder leaves its files alone`() = runTest {
        file(a, family)
        filing.release(family)
        assertEquals(emptyList<Move>(), planned())
        assertEquals(mapOf(a.key to Verdict.Keep), verdicts)
        assertEquals(listOf(a, b), library.items.value)
    }

    @Test fun `files in the trash lose their decision and their plan`() = runTest {
        file(a, family); file(b, family)
        library.remove(a)
        assertEquals(setOf(a.key), filing.settleTrashed(setOf(a.key, b.key)))
        assertEquals(setOf(b.key), verdicts.keys)
        assertEquals(mapOf(b.key to family), store.plans.value)
    }

    @Test fun `a folder only leaves the list once it is empty`() = runTest {
        val late = photo(8, folder = "pictures/famille/")
        library.add(late)
        assertFalse(filing.releaseIfEmpty(family))
        assertEquals(setOf(family), store.folders.value)
        library.remove(late)
        assertTrue(filing.releaseIfEmpty(family))
        assertEquals(emptySet<String>(), store.folders.value)
    }

    @Test fun `one folder can be sorted on its own`() = runTest {
        val shared = photo(7, folder = "Pictures/Partage/")
        library.add(shared)
        val id = LotId.parse(LotId.Folder("Pictures/Partage/").code)!!
        assertEquals(listOf(shared), triage.overview.first().lot(id)!!.items)
        triage.decide(shared, Verdict.Keep)
        assertNull(triage.overview.first().lot(id))
    }
}
