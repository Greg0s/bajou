package fr.bajou.core.compress

import fr.bajou.core.media.MediaKind
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PickingTest {
    private val files = lightenings(
        listOf(photo(1, "2026-08-01"), photo(2, "2026-08-03"), photo(3, "2026-06-10", 9_000_000, "Pictures/WhatsApp/"), video(4, bytes = 480_000_000), photo(5, "2026-08-02", 100_000)),
        CompressionSettings.Optimal,
    )
    private fun groups(order: PickOrder, kind: MediaKind? = null) = pickGroups(files, order, kind, ZoneOffset.UTC)
    private fun PickGroup.ids() = files.map { it.item.id }

    @Test fun `only files that get lighter are offered, heaviest gain first`() {
        assertEquals(listOf(4L, 3L), files.take(2).map { it.item.id })
        assertTrue(files.none { it.item.id == 5L })
        assertEquals(plan(files.map { it.item }, CompressionSettings.Optimal, emptySet()).gain, files.sumOf { it.gain })
    }

    @Test fun `months go from the latest to the oldest`() {
        val months = groups(PickOrder.Month, MediaKind.Photo)
        assertEquals(listOf(YearMonth.of(2026, 8), YearMonth.of(2026, 6)), months.map { it.month })
        assertEquals(listOf(2L, 1L), months[0].ids())
    }

    @Test fun `folders go from the heaviest gain to the lightest`() {
        assertEquals("Pictures/WhatsApp/", groups(PickOrder.Folder, MediaKind.Photo)[0].folder)
        assertEquals(files.size, groups(PickOrder.Folder).sumOf { it.files.size })
    }

    @Test fun `the heaviest files stand in one group`() {
        assertEquals(files.map { it.item.id }, groups(PickOrder.Heaviest).single().ids())
        assertEquals(listOf(4L), groups(PickOrder.Heaviest, MediaKind.Video).single().ids())
    }
}
