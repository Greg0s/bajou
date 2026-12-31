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
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import java.time.ZoneOffset
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CopiesTest {
    /** What each file holds, by id. Files with the same size and no entry are different. */
    private val contents = HashMap<Long, String>()
    private val opened = mutableListOf<Long>()
    private val reader = object : CopyReader {
        override suspend fun fingerprints(items: List<MediaItem>) = items.onEach { opened += it.id }.associate { it.key to Fingerprint(contents[it.id] ?: "own ${it.id}") }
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
        for (at in listOf(0, 70_000, 262_144, file.lastIndex)) {
            assertFalse("byte $at", sameContent(ArraySource(file), ArraySource(file.clone().also { it[at] = (it[at] + 1).toByte() })))
        }
    }
}
