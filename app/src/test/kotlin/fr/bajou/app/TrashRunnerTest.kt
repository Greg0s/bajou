package fr.bajou.app

import fr.bajou.app.ui.folders.TrashRunner
import fr.bajou.app.ui.folders.TrashState
import fr.bajou.core.folders.Filing
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeFileMover
import fr.bajou.core.testing.FakeFolderStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.Triage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** A folder too large for a single question to Android. */
class TrashRunnerTest {
    private val family = "Pictures/Famille/"
    private val files = List(2_500) { photo(it + 1L, folder = family) }
    private val library = FakeMediaLibrary(*files.toTypedArray())
    private val decisions = FakeDecisionStore()
    private val folders = FakeFolderStore(family)
    private val filing = Filing(library, decisions, folders, Triage(library, decisions), FakeFileMover(library))

    private suspend fun TrashRunner.answer(accepted: Boolean): List<MediaItem> = questions.first().also {
        if (accepted) library.remove(*it.toTypedArray())
        answered(accepted)
    }
    private suspend fun TrashRunner.done() = state.first { it != TrashState.Working }

    @Test fun `asks again until the folder is empty`() = runTest {
        val runner = TrashRunner(filing, this)
        runner.start(files, family)
        assertEquals(listOf(1_000, 1_000, 500), List(3) { runner.answer(true).size })
        assertEquals(TrashState.Done(2_500, 0, folderGone = true), runner.done())
        assertEquals(emptySet<String>(), folders.folders.value)
    }

    @Test fun `a refusal stops there and keeps the folder`() = runTest {
        val runner = TrashRunner(filing, this)
        runner.start(files, family)
        runner.answer(true); runner.answer(false)
        assertEquals(TrashState.Done(1_000, 0, folderGone = false), runner.done())
        assertEquals(1_500, library.items.value.size)
        assertEquals(setOf(family), folders.folders.value)
        runner.start(library.items.value.take(1))
        runner.answer(false)
        assertEquals("nothing happened, nothing to say", TrashState.Idle, runner.done())
    }
}
