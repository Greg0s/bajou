package fr.bajou.core.copies

import fr.bajou.core.details.ArraySource
import fr.bajou.core.details.ByteSource
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.testing.FakeCopyStore
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

private class CountedWrites(private val store: DecisionStore) : DecisionStore by store {
    var count = 0
    override suspend fun decide(keys: Collection<MediaKey>, verdict: Verdict, completes: Map<YearMonth, MediaKey>) { count++; store.decide(keys, verdict, completes) }
}

class CopiesTest {
    /** What each file holds, by id. Files with the same size and no entry are different. */
    private val contents = HashMap<Long, String>()
    private val opened = mutableListOf<Long>()
    /** What only a full reading shows. */
    private val inside = HashMap<Long, String>()
    private val readWhole = mutableListOf<Long>()
    private val unreadable = HashSet<Long>()
    private val reader = object : CopyReader {
        override suspend fun fingerprints(items: List<MediaItem>) = items.onEach { opened += it.id }.associate { it.key to Fingerprint(contents[it.id] ?: "own ${it.id}") }
        override suspend fun wholePrints(items: List<MediaItem>) = items.filter { it.id !in unreadable }.onEach { readWhole += it.id }.associate { it.key to Fingerprint(inside[it.id] ?: "alike") }
        override suspend fun identical(a: MediaItem, b: MediaItem) = contents[a.id] != null && contents[a.id] == contents[b.id]
    }
    private val mine = MutableStateFlow(emptySet<String>())
    private val wall = MutableStateFlow(emptyList<MediaKey>())
    private val decisions = FakeDecisionStore()
    private val store = FakeCopyStore()
    private fun copies(vararg items: MediaItem) =
        FakeMediaLibrary(*items).let { Copies(it, Triage(it, decisions) { ZoneOffset.UTC }, mine, wall, reader, store) }

    private fun same(vararg items: MediaItem) = items.forEach { contents[it.id] = "same" }
    private suspend fun Copies.all() = found.first { !it.searching }.groups.map { group -> group.items.map { it.id } }

    private val camera = photo(1, bytes = 100)
    private val received = photo(2, bytes = 100, folder = "Android/media/com.whatsapp/WhatsApp Images/")
    private val filed = photo(3, bytes = 100, folder = "Pictures/Famille/")

    @Test fun onlyFilesOfTheSameWeightAreOpened() = runBlocking {
        same(camera, received)
        val finder = copies(received, camera, photo(4, bytes = 101), video(5, bytes = 300))
        assertEquals(listOf(listOf(1L, 2L)), finder.all())
        assertEquals(setOf(1L, 2L), opened.toSet())
    }

    @Test fun theSameWeightIsNotEnough() = runBlocking {
        assertEquals(emptyList<Any>(), copies(camera, received).all())
    }

    /** DSC_0343, DSC_0344 and DSC_0345, taken one after the other. */
    @Test fun aGroupIsReadWholeBeforeItShows() = runBlocking {
        val burst = (1L..4L).map { photo(it, bytes = 100) }
        burst.forEach { contents[it.id] = "same" }
        inside[3] = "another smile"
        assertEquals("only what is the same to the last byte", listOf(listOf(1L, 2L, 4L)), copies(*burst.toTypedArray(), photo(9, bytes = 100)).all())
        assertEquals("nothing else is read whole", setOf(1L, 2L, 3L, 4L), readWhole.toSet())
        inside[4] = "another smile"
        val two = copies(*burst.toTypedArray()).found.first { !it.searching }.groups
        assertEquals(setOf(setOf(1L, 2L), setOf(3L, 4L)), two.map { group -> group.items.map { it.id }.toSet() }.toSet())
        assertEquals("each group is told apart", 2, two.map { it.fingerprint }.toSet().size)
        unreadable += 2
        assertEquals("a file that cannot be read whole is no copy", listOf(listOf(3L, 4L)), copies(*burst.toTypedArray()).all())
    }

    @Test fun manyGroupsShowAsTheyAreRead() = runBlocking {
        val items = pairs(20)
        val seen = copies(*items.toTypedArray()).found.transformWhile { emit(it); it.searching }.toList()
        assertEquals(listOf(8, 16, 20), seen.map { it.groups.size })
        assertEquals(listOf(true, true, false), seen.map { it.searching })
    }

    @Test fun alreadySortedFilesCountButNotDiscardedOnes() = runBlocking {
        same(camera, received, filed)
        decisions.decide(camera.key, Verdict.Keep, null)
        decisions.decide(received.key, Verdict.Discard, null)
        assertEquals(listOf(listOf(1L, 3L)), copies(camera, received, filed).all())
    }

    @Test fun theBestPlacedCopyIsKept() = runBlocking {
        same(camera, received, filed)
        val finder = copies(received, filed, camera)
        assertEquals("camera, any folder, another app", listOf(listOf(1L, 3L, 2L)), finder.all())
        mine.value = setOf("pictures/famille/")
        assertEquals("a folder of the person comes first", listOf(listOf(3L, 1L, 2L)), copies(received, filed, camera).all())
        wall.value = listOf(received.key)
        assertEquals("the wall before all", listOf(listOf(2L, 3L, 1L)), copies(received, filed, camera).all())
    }

    @Test fun settlingMarksTheOthersAndKeepsTheDecision() = runBlocking {
        same(camera, received)
        decisions.decide(received.key, Verdict.Keep, null)
        val finder = copies(camera, received)
        val group = finder.found.first { !it.searching }.groups.single()
        assertEquals(CopiesSettled(1, 0), finder.settle(listOf(CopyChoice(group, setOf(camera.key)))))
        assertEquals(mapOf(camera.key to Verdict.Keep, received.key to Verdict.Discard), decisions.history.value.verdicts)
        assertEquals(emptyList<Any>(), finder.all())
    }

    @Test fun aFileThatChangedMeanwhileIsLeftAlone() = runBlocking {
        same(camera, received)
        val finder = copies(camera, received)
        val group = finder.found.first { !it.searching }.groups.single()
        contents[2] = "edited"
        assertEquals(CopiesSettled(0, 1), finder.settle(listOf(CopyChoice(group, setOf(camera.key)))))
        assertEquals(emptyMap<Any, Any>(), decisions.history.value.verdicts)
        contents[2] = "same"
        assertEquals("not offered as a copy again", emptyList<Any>(), finder.all())
    }

    @Test fun copiesKeptOnPurposeComeBackOnlyWithANewOne() = runBlocking {
        same(camera, filed, received)
        val before = copies(camera, filed)
        val group = before.found.first { !it.searching }.groups.single()
        before.settle(listOf(CopyChoice(group, setOf(camera.key, filed.key))))
        assertEquals(emptyList<Any>(), before.all())
        assertEquals(listOf(listOf(1L, 3L, 2L)), copies(camera, filed, received).all())
    }

    /** Pairs of the same photo: 1 and 1001, 2 and 1002... */
    private fun pairs(count: Int) = (1L..count).flatMap { listOf(photo(it, bytes = 100 + it), photo(1000 + it, bytes = 100 + it)) }
        .onEach { contents[it.id] = "pair ${it.id % 1000}" }

    private fun choicesOf(items: List<MediaItem>) = items.chunked(2).map { CopyChoice(CopyGroup(Fingerprint("${it[0].id}"), it), setOf(it[0].key)) }

    @Test fun hundredsOfCopiesAreSavedTogether() = runBlocking {
        val items = pairs(300)
        val writes = CountedWrites(decisions)
        val library = FakeMediaLibrary(*items.toTypedArray())
        val finder = Copies(library, Triage(library, writes) { ZoneOffset.UTC }, mine, wall, reader, store, clock = TestTimeSource())
        assertEquals(CopiesSettled(300, 0), finder.settle(choicesOf(items)))
        assertEquals(1, writes.count)
        assertEquals(300, decisions.history.value.verdicts.size)
    }

    @Test fun aLongComparisonIsSavedOnTheWay() = runBlocking {
        val items = pairs(4)
        val time = TestTimeSource()
        val slow = object : CopyReader by reader {
            override suspend fun identical(a: MediaItem, b: MediaItem) = reader.identical(a, b).also { time += 600.milliseconds }
        }
        val library = FakeMediaLibrary(*items.toTypedArray())
        val finder = Copies(library, Triage(library, decisions) { ZoneOffset.UTC }, mine, wall, slow, store, clock = time)
        val saved = mutableListOf<Int>()
        finder.settle(choicesOf(items)) { saved += decisions.history.value.verdicts.size }
        assertEquals(listOf(0, 2, 2, 4), saved)
    }

    @Test fun stoppingHalfwaySavesWhatWasCompared() = runBlocking {
        val items = pairs(5)
        val finder = copies(*items.toTypedArray())
        launch { finder.settle(choicesOf(items)) { done -> if (done == 3) throw CancellationException() } }.join()
        assertEquals(mapOf(1001L to Verdict.Discard, 1002L to Verdict.Discard, 1003L to Verdict.Discard), decisions.history.value.verdicts.mapKeys { it.key.id })
    }

    @Test fun oneCopyAlwaysStays() {
        assertThrows(IllegalArgumentException::class.java) { CopyChoice(CopyGroup(Fingerprint("a"), listOf(camera, received)), emptySet()) }
    }

    @Test fun theFingerprintSeesAChangeAtEitherEnd() {
        val file = Random(1).nextBytes(3_000_000)
        fun changed(at: Int) = ArraySource(file.clone().also { it[at] = (it[at] + 1).toByte() })
        val print = fingerprint(ArraySource(file))
        assertEquals(print, fingerprint(ArraySource(file.clone())))
        assertNotEquals("date and place of a photo", print, fingerprint(changed(400)))
        assertNotEquals("date and place of a video", print, fingerprint(changed(file.size - 500)))
        assertNotEquals("another size", print, fingerprint(ArraySource(file.copyOf(2_999_999))))
        for (size in listOf(0, 1, 196_608, 196_609)) fingerprint(ArraySource(file.copyOf(size)))
    }

    @Test fun aLargeVideoIsBarelyRead() {
        var read = 0L
        val huge = object : ByteSource {
            override val size = 4_000_000_000L
            override fun read(offset: Long, count: Int): ByteArray { assertTrue(offset >= 0 && offset + count <= size); read += count; return ByteArray(count) }
        }
        fingerprint(huge)
        assertEquals(196_608L, read)
    }

    @Test fun everyByteCountsBeforeAnythingGoes() {
        val file = Random(1).nextBytes(3_000_000)
        assertTrue(sameContent(ArraySource(file), ArraySource(file.clone())))
        assertEquals(wholePrint(ArraySource(file)), wholePrint(ArraySource(file.clone())))
        for (at in listOf(0, 70_000, 262_144, file.lastIndex)) {
            assertNotEquals("byte $at", wholePrint(ArraySource(file)), wholePrint(ArraySource(file.clone().also { it[at] = (it[at] + 1).toByte() })))
            assertFalse("byte $at", sameContent(ArraySource(file), ArraySource(file.clone().also { it[at] = (it[at] + 1).toByte() })))
        }
    }
}
