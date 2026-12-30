package fr.bajou.core.folders

import fr.bajou.core.media.FilesInUse
import fr.bajou.core.media.MediaKey
import fr.bajou.core.testing.photo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedFileMoverTest {
    private val inUse = FilesInUse()
    private val renamed = ArrayList<Pair<MediaKey, MediaKey>>()
    private val item = photo(1)
    private fun mover(move: FileMover) = SharedFileMover(move, inUse) { old, new -> renamed += old to new }

    @Test fun `a file being compressed stays where it is, then moves`() = runBlocking {
        val mover = mover { file, folder -> file.copy(folder = folder) }
        inUse.use(item.key) { assertNull(mover.move(item, "Pictures/A/")); true }
        assertEquals("Pictures/A/", mover.move(item, "Pictures/A/")?.folder)
        assertEquals("the key did not change", emptyList<Any>(), renamed)
    }

    @Test fun `a new key is announced, a failure is not`() = runBlocking {
        val moved = item.copy(id = 7, folder = "Pictures/A/")
        assertEquals(moved, mover { _, _ -> moved }.move(item, "Pictures/A/"))
        assertNull(mover { _, _ -> null }.move(item, "Pictures/A/"))
        assertEquals(listOf(item.key to moved.key), renamed)
    }
}
