package fr.bajou.core.folders

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.Verdict
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class FoldersTest {
    private val now = Instant.parse("2026-12-29T12:00:00Z")
    private fun many(count: Int, from: Long, folder: String, day: String = "2026-08-12") = List(count) { photo(from + it, day, folder = folder) }
    private fun of(items: List<MediaItem>, kept: List<MediaItem> = emptyList(), mine: Set<String> = emptySet(), plans: Map<MediaKey, String> = emptyMap()) =
        folders(items, kept.associate { it.key to Verdict.Keep }, mine, plans, now)

    @Test fun `each file is in exactly one place`() {
        val items = many(8, 1, "DCIM/Camera/") + many(7, 10, "Pictures/Famille/") + many(6, 20, "Pictures/Screenshots/") +
            many(9, 30, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/") + many(1, 40, "Pictures/A/") + many(2, 50, "Pictures/B/") +
            many(6, 60, "Pictures/Sorted/")
        val folders = of(items, kept = many(6, 60, "Pictures/Sorted/"), mine = setOf("Pictures/Famille/"))
        assertEquals(listOf("Famille"), folders.mine.map { it.name })
        assertEquals(6, folders.screenshots!!.items.size)
        assertEquals(listOf("WhatsApp Images"), folders.toSort.map { it.name })
        assertEquals(listOf("A", "B"), folders.small.map { it.name })
        assertEquals(listOf("Camera", "Sorted"), folders.others.map { it.name })
        val shown = (folders.mine + folders.screenshots!! + folders.toSort + folders.small + folders.others).flatMap { it.items }
        assertEquals(items.map { it.id }.sorted(), shown.map { it.id }.sorted())
    }

    @Test fun `an empty folder of mine is shown, and case does not split a folder`() {
        val folders = of(many(2, 1, "Pictures/famille/"), mine = setOf("Pictures/Voyages/", "Pictures/Famille/"))
        assertEquals(listOf("Famille" to 2, "Voyages" to 0), folders.mine.map { it.name to it.items.size })
        assertEquals(emptyList<Folder>(), folders.small + folders.toSort)
    }

    @Test fun `one small folder alone has nothing to be grouped with`() {
        val folders = of(many(1, 1, "Pictures/A/"))
        assertEquals(emptyList<Folder>(), folders.small)
        assertEquals(listOf("A"), folders.toSort.map { it.name })
    }

    @Test fun `screenshots older than six months are counted`() {
        val folders = of(many(2, 1, "Pictures/Screenshots/", "2026-06-28") + many(3, 10, "DCIM/Screenshots/", "2026-07-01"))
        assertEquals(5, folders.screenshots!!.items.size)
        assertEquals(2, folders.oldScreenshots)
        assertEquals("DCIM/Screenshots/", folders.screenshots!!.path)
    }

    @Test fun `a plan counts only for a kept file that is not there yet`() {
        val (kept, unsorted, there) = many(2, 1, "DCIM/Camera/") + many(1, 3, "Pictures/Famille/")
        val plans = listOf(kept, unsorted, there).associate { it.key to "Pictures/Famille/" }
        assertEquals(listOf(Move(kept, "Pictures/Famille/")), of(listOf(kept, unsorted, there), kept = listOf(kept, there), plans = plans).planned)
    }

    @Test fun `folder names`() {
        assertEquals("Pictures/Été 2026/", newFolderPath("  E\u0301té 2026 "))
        for (bad in listOf("", "  ", "a/b", "..", ".hidden", "a:b", "x.", "a\nb", "x".repeat(61))) assertNull(bad, newFolderPath(bad))
    }

    @Test fun `only folders Android accepts can receive files`() {
        for (path in listOf("Pictures/Famille/", "DCIM/Voyages/")) assertTrue(path, canReceive(path))
        for (path in listOf("Pictures/", "Download/", "Movies/A/", "Android/media/com.whatsapp/WhatsApp/")) assertFalse(path, canReceive(path))
    }

    @Test fun `camera folders`() {
        for (path in listOf("DCIM/", "DCIM/Camera/", "DCIM/100ANDRO/")) assertTrue(path, isCamera(path))
        for (path in listOf("DCIM/Voyages/", "Pictures/Camera/")) assertFalse(path, isCamera(path))
    }
}
