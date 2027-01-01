package fr.bajou.core.compress

import fr.bajou.core.media.FilesInUse
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.testing.FakeCompressionEngine
import fr.bajou.core.testing.FakeCompressionStore
import fr.bajou.core.testing.FakeOriginalReplacer
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CompressionJobTest {
    @get:Rule val folder = TemporaryFolder()
    private val engine = FakeCompressionEngine()
    private val replacer = FakeOriginalReplacer()
    private val store = FakeCompressionStore()
    private val files = (1L..4L).map { photo(it) }
    private val plan = plan(files, CompressionSettings.Optimal)
    private fun TestScope.job() = CompressionJob(engine, replacer, store, { folder.root }, backgroundScope)

    @Test fun `replaces each file and says why others stay`() = runTest {
        engine.refused[2] = SkipReason.AlreadyLight
        engine.refused[3] = SkipReason.WeightTooLow
        val job = job()
        job.start(plan, CompressionSettings.Light); runCurrent()
        val end = job.state.value!!
        assertFalse(end.running)
        assertEquals(1f, end.progress)
        assertEquals(2 to 6_000_000L, end.compressed to end.gained)
        assertEquals(mapOf(SkipReason.AlreadyLight to 1, SkipReason.WeightTooLow to 1), end.skipped)
        assertEquals(listOf(1L, 4L), replacer.replaced)
        assertEquals(1, replacer.recovered)
        // Another setting could still reach the weight of file 3.
        assertEquals(setOf(files[0].key, files[1].key, files[3].key), store.handled.value)
        assertTrue(engine.asked.all { it.second == CompressionSettings.Light })
        job.clear()
        assertNull(job.state.value)
    }

    @Test fun `leaves alone a file that another part of the app is writing or left half written`() = runTest {
        val inUse = FilesInUse { setOf(files[2].key) }
        val writing = CompletableDeferred<Unit>()
        backgroundScope.launch { inUse.use(files[1].key) { writing.await() } }; runCurrent()
        val job = CompressionJob(engine, replacer, store, { folder.root }, backgroundScope, inUse)
        job.start(plan, CompressionSettings.Optimal); runCurrent()
        assertEquals(listOf(1L, 4L), replacer.replaced)
        assertEquals("offered again later", setOf(files[0].key, files[3].key), store.handled.value)
        writing.complete(Unit); runCurrent()
        assertNotNull(inUse.use(files[1].key) {})
    }

    @Test fun `keeping the originals adds copies that are not offered again`() = runTest {
        val copies = ArrayList<Pair<Long, MediaKey>>()
        val job = CompressionJob(engine, replacer, store, { folder.root }, backgroundScope) { original, copy -> copies += original.id to copy }
        job.start(plan, CompressionSettings.Optimal, Originals.Keep); runCurrent()
        val end = job.state.value!!
        assertEquals("nothing is freed", listOf(4L, 0L, 0L), listOf(end.compressed.toLong(), end.gained, end.expectedGain))
        assertEquals(emptyList<Long>() to listOf(1L, 2L, 3L, 4L), replacer.replaced to replacer.copied)
        assertEquals(files.map { it.id }, copies.map { it.first })
        assertEquals(files.map { it.key }.toSet() + copies.map { it.second }, store.handled.value)
    }

    @Test fun `videos go to the chosen folder and photos stay`() = runTest {
        store.setOutputs(Outputs(videos = "Movies/Films/"))
        val elsewhere = listOf(video(5), video(6).copy(folder = "movies/films/"), video(7), video(8))
        val moved = ArrayList<MediaItem>()
        val followed = ArrayList<Pair<MediaKey, MediaKey>>()
        val job = CompressionJob(engine, replacer, store, { folder.root }, backgroundScope, mover = { item, to ->
            // By then the file must be lighter and never offered again, whatever happens to the move.
            assertTrue(item.id in replacer.replaced && item.key in store.handled.value)
            moved += item
            assertEquals("Movies/Films/", to)
            if (item.id == 7L) null else item.copy(id = if (item.id == 8L) 80 else item.id, folder = to)
        }, onNewKey = { old, new -> followed += old to new.key })
        job.start(CompressionPlan(files + elsewhere, 0, 0), CompressionSettings.Optimal); runCurrent()
        assertEquals("the one already there does not move", listOf(5L, 7L, 8L), moved.map { it.id })
        assertEquals("the mover checks the size", elsewhere[0].sizeBytes / 4, moved[0].sizeBytes)
        val end = job.state.value!!
        assertEquals("still a success", 8 to 1, end.compressed to end.unmoved)
        val renamed = elsewhere[3].copy(id = 80).key
        assertEquals(listOf(elsewhere[3].key to renamed), followed)
        assertTrue(renamed in store.handled.value)
    }

    @Test fun `copies go to the chosen folder and originals never move`() = runTest {
        store.setOutputs(Outputs(photos = "Pictures/Light/"))
        val job = CompressionJob(engine, replacer, store, { folder.root }, backgroundScope, mover = { _, _ -> error("an original moves") })
        job.start(CompressionPlan(listOf(photo(1), video(2)), 0, 0), CompressionSettings.Optimal, Originals.Keep); runCurrent()
        assertEquals(listOf("Pictures/Light/", null), replacer.copyFolders)
        assertEquals(0, job.state.value!!.unmoved)
    }

    @Test fun `a file still to repair comes first`() = runTest {
        replacer.broken = photo(9)
        val job = job()
        job.start(plan(listOf(photo(1)), CompressionSettings.Optimal), CompressionSettings.Optimal)
        job.state.first { it?.running == false }
        assertEquals(emptyList<Any>(), engine.asked)
    }

    @Test fun `stopping leaves the current file alone`() = runTest {
        engine.held[2] = CompletableDeferred()
        val job = job()
        job.start(plan, CompressionSettings.Optimal); runCurrent()
        assertEquals(files[1], job.state.value!!.current)
        assertEquals(1.5f / 4, job.state.value!!.progress)
        job.start(plan, CompressionSettings.Optimal); runCurrent()
        assertEquals("a second start changes nothing", 1, job.state.value!!.done)
        job.stop()
        assertEquals(listOf(1L), replacer.replaced)
        assertFalse(job.state.value!!.running)
        assertEquals(setOf(files[0].key), store.handled.value)
        assertEquals(0, folder.root.list()!!.size)
    }

    @Test fun `a full phone stops the run and can be continued`() = runTest {
        replacer.space = 9_000_000
        val job = job()
        job.start(plan, CompressionSettings.Optimal); runCurrent()
        assertTrue(job.state.value!!.outOfSpace)
        assertEquals(listOf(1L, 2L), replacer.replaced)
        replacer.deleteKept()
        job.start(plan(compressible(files, store.handled.value, emptyMap()), CompressionSettings.Optimal), CompressionSettings.Optimal); runCurrent()
        assertEquals(listOf(1L, 2L, 3L, 4L), replacer.replaced)
        assertFalse(job.state.value!!.outOfSpace)
    }

    @Test fun `the plan keeps what is worth it, best gain first`() {
        val small = photo(5, bytes = 300_000)
        val raw = photo(6).copy(name = "IMG_6.DNG")
        val film = video(7).copy(duration = Duration.ofSeconds(20), width = 1920, height = 1080)
        val plan = plan(compressible(files + small + raw + film, setOf(files[0].key), emptyMap()), CompressionSettings.Optimal)
        assertEquals(listOf(7L, 2L, 3L, 4L), plan.items.map { it.id })
        assertEquals(212_000_000L, plan.before)
        assertTrue(plan.gain in 180_000_000..plan.before)
    }
}
