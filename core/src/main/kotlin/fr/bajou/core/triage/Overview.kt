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
    val room: RoomState,
) {
    /** Files still to sort. Built here, away from the main thread, as the sorting screen needs it after each decision. */
    val pending: Set<MediaKey> = lots.flatMapTo(HashSet()) { lot -> lot.items.map { it.key } }
    val pendingCount get() = pending.size
    val nextLot get() = lots.firstOrNull()

    fun lot(id: LotId): Lot? {
        if (id !is LotId.Folder) return lots.firstOrNull { it.id == id }
        val files = lots.flatMap { it.items }.filter { sameFolder(it.folder, id.path) }.sortedWith(latestFirst)
        return if (files.isEmpty()) null else Lot(id, files)
    }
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
    val sortedMonths = history.sortedMonths.sortedDescending()
    return Overview(
        itemCount = items.size,
        sizeBytes = items.sumOf { it.sizeBytes },
        lots = lots.sortedWith(compareBy<Lot> { it.id.pass }.thenByDescending { (it.id as? LotId.Month)?.month }),
        sortedMonths = sortedMonths,
        toDiscard = items.filter { history.verdicts[it.key] == Verdict.Discard }.sortedWith(latestFirst),
        verdicts = history.verdicts,
        room = roomState(items.size, pending.map { it.month(zone) }, sortedMonths, lots.size),
    )
}

/** The months that deciding all of [chosen] finishes, each with the file that finishes it. A month with another unsorted file is left out. */
fun monthsCompletedBy(chosen: Collection<MediaItem>, items: List<MediaItem>, history: TriageHistory, zone: ZoneId): Map<YearMonth, MediaKey> {
    val months = chosen.associate { it.month(zone) to it.key }
    val keys = chosen.mapTo(HashSet()) { it.key }
    val open = items.filter { it.key !in keys && it.key !in history.verdicts }.mapTo(HashSet()) { it.month(zone) }
    return months - open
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
