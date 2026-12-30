package fr.bajou.core.compress

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.core.triage.month
import java.time.YearMonth
import java.time.ZoneId

/** A file that would get lighter, and by how much. */
data class Lightening(val item: MediaItem, val gain: Long)

/** Every file worth compressing with [settings], heaviest gain first. */
fun lightenings(items: List<MediaItem>, settings: CompressionSettings): List<Lightening> =
    plan(items, settings, emptySet()).items.map { Lightening(it, it.sizeBytes - estimate(it, settings).bytes) }

/** How the person looks for files among thousands. */
enum class PickOrder { Month, Folder, Heaviest }

/** Files picked together with one tap. [month] or [folder] says what they share, neither does when all are in one group. */
data class PickGroup(val month: YearMonth?, val folder: String?, val files: List<Lightening>) {
    val key = month?.toString() ?: folder ?: ""
    val gain = files.sumOf { it.gain }
}

/** Latest month first, heaviest folder first. Inside a group, the latest file is first, unless weight is what matters. */
fun pickGroups(files: List<Lightening>, order: PickOrder, kind: MediaKind?, zone: ZoneId): List<PickGroup> {
    val shown = if (kind == null) files else files.filter { it.item.kind == kind }
    val latest by lazy { shown.sortedByDescending { it.item.takenAt } }
    return when (order) {
        PickOrder.Month -> latest.groupBy { it.item.month(zone) }.map { (month, files) -> PickGroup(month, null, files) }
        PickOrder.Folder -> latest.groupBy { it.item.folder }.map { (folder, files) -> PickGroup(null, folder, files) }.sortedByDescending { it.gain }
        PickOrder.Heaviest -> if (shown.isEmpty()) emptyList() else listOf(PickGroup(null, null, shown))
    }
}
