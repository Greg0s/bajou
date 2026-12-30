package fr.bajou.core.triage

import fr.bajou.core.folders.sameFolder
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import java.time.YearMonth
import java.time.ZoneId

/** The state of the phone. It is computed from the files present and never stored, so it cannot drift from them. */
data class Overview(
    val itemCount: Int,
    val sizeBytes: Long,
    /** What is left to sort, most rewarding first. Each unsorted file is in exactly one lot. */
    val lots: List<Lot>,
    /** Months sorted once, latest first. A month stays here when files are added to it later. */
    val sortedMonths: List<YearMonth>,
    /** Files marked to discard and still on the phone, waiting for the final check. */
    val toDiscard: List<MediaItem>,
    val verdicts: Map<MediaKey, Verdict>,
) {
    val pendingCount = lots.sumOf { it.items.size }
    val nextLot get() = lots.firstOrNull()

    val room get() = when {
        pendingCount == 0 -> Room.Tidy
        pendingCount * 5 <= itemCount -> Room.Fresh
        else -> Room.Messy
    }

    fun lot(id: LotId): Lot? {
        if (id !is LotId.Folder) return lots.firstOrNull { it.id == id }
        val files = lots.flatMap { it.items }.filter { sameFolder(it.folder, id.path) }.sortedWith(latestFirst)
        return if (files.isEmpty()) null else Lot(id, files)
    }
}

/** How the room looks. It follows the files present, so new photos never undo what was already sorted. */
enum class Room {
    /** Most files are still to sort. */
    Messy,

    /** At least four files out of five are sorted: only the latest ones are left. */
    Fresh,
    Tidy,
}

/** From this size a video is worth looking at before anything else. */
const val HEAVY_VIDEO_BYTES = 50_000_000L

private val latestFirst = compareByDescending(MediaItem::takenAt).thenByDescending(MediaItem::id)

val MediaItem.isScreenshot get() = folder.split('/').any { it.equals("Screenshots", ignoreCase = true) }

fun MediaItem.month(zone: ZoneId): YearMonth = YearMonth.from(takenAt.atZone(zone))

fun overview(items: List<MediaItem>, history: TriageHistory, zone: ZoneId): Overview {
    val pending = items.filter { it.key !in history.verdicts }
    val lots = pending.groupBy { it.lotId(zone) }.map { (id, files) ->
        Lot(id, files.sortedWith(if (id == LotId.HeavyVideos) compareByDescending(MediaItem::sizeBytes).then(latestFirst) else latestFirst))
    }
    return Overview(
        itemCount = items.size,
        sizeBytes = items.sumOf { it.sizeBytes },
        lots = lots.sortedWith(compareBy<Lot> { it.id.pass }.thenByDescending { (it.id as? LotId.Month)?.month }),
        sortedMonths = history.sortedMonths.sortedDescending(),
        toDiscard = items.filter { history.verdicts[it.key] == Verdict.Discard }.sortedWith(latestFirst),
        verdicts = history.verdicts,
    )
}

/** The month that deciding [item] finishes, or null while other files of that month are unsorted. */
fun monthCompletedBy(item: MediaItem, items: List<MediaItem>, history: TriageHistory, zone: ZoneId): YearMonth? {
    val month = item.month(zone)
    return month.takeIf { items.none { it.key != item.key && it.key !in history.verdicts && it.month(zone) == month } }
}

private val LotId.pass get() = when (this) {
    LotId.HeavyVideos -> 0
    LotId.Screenshots -> 1
    is LotId.Month, is LotId.Folder -> 2
}

private fun MediaItem.lotId(zone: ZoneId): LotId = when {
    kind == MediaKind.Video && sizeBytes >= HEAVY_VIDEO_BYTES -> LotId.HeavyVideos
    isScreenshot -> LotId.Screenshots
    else -> LotId.Month(month(zone))
}
