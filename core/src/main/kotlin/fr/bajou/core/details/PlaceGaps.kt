package fr.bajou.core.details

import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.triage.isScreenshot
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Photos taken in a row that do not say where.
 * [suggestion] is where photos taken around the same time were, and [neighbors] how many of them there are.
 */
data class PlaceGap(val items: List<MediaItem>, val suggestion: GeoPoint?, val neighbors: Int)

/** Longest wait between two photos of the same outing. */
private val SAME_OUTING: Duration = Duration.ofHours(12)
private const val SAME_AREA_KM = 25.0

/** Groups the camera's photos without a place, except the [placeless] ones. Those with a suggestion come first, then the latest. */
fun placeGaps(items: List<MediaItem>, index: PlaceIndex, placeless: Set<MediaKey> = emptySet()): List<PlaceGap> {
    val shots = items.filter { it.isFromCamera && index.known[it.key].let { place -> place != null && place != KnownPlace.Unreadable } }
        .sortedWith(compareBy(MediaItem::takenAt).thenBy(MediaItem::id))
    val located = shots.filter { index.place(it) != null }

    /** Where the first located photo taken at [time] or later is in [located]. */
    fun from(time: Instant) = located.binarySearch { if (it.takenAt < time) -1 else 1 }.let { -it - 1 }

    /** The closest located photo in time, unless the person was on the move. */
    fun anchor(item: MediaItem): MediaItem? {
        val next = located.binarySearchBy(item.takenAt) { it.takenAt }.let { if (it < 0) -it - 1 else it }
        val around = listOfNotNull(located.getOrNull(next - 1), located.getOrNull(next)).filter { item.isNear(it) }
        val closest = around.minByOrNull { Duration.between(it.takenAt, item.takenAt).abs() } ?: return null
        return closest.takeIf { around.all { index.place(it)!!.distanceKm(index.place(closest)!!) <= SAME_AREA_KM } }
    }

    class Draft(val anchor: MediaItem?) { val items = ArrayList<MediaItem>() }
    val drafts = ArrayList<Draft>()
    for (item in shots) {
        if (index.place(item) != null || item.key in placeless) continue
        val anchor = anchor(item)
        val last = drafts.lastOrNull()
        val continues = last != null && last.items.last().isNear(item) && when {
            anchor == null || last.anchor == null -> anchor == last.anchor
            else -> index.place(anchor)!!.distanceKm(index.place(last.anchor)!!) <= SAME_AREA_KM
        }
        val draft = if (continues) last else Draft(anchor).also { drafts += it }
        draft.items += item
    }
    return drafts.map { draft ->
        val point = draft.anchor?.let { index.place(it)!! }
        val first = draft.items.first()
        val last = draft.items.last()
        // Only the photos of those hours: going through years of them for each gap takes seconds.
        val around = located.subList(from(first.takenAt - SAME_OUTING), from(last.takenAt + SAME_OUTING.plusNanos(1)))
        val neighbors = if (point == null) 0 else around.count { near ->
            (near.isNear(first) || near.isNear(last)) && index.place(near)!!.distanceKm(point) <= SAME_AREA_KM
        }
        PlaceGap(draft.items, point, neighbors)
    }.sortedWith(compareBy<PlaceGap> { it.suggestion == null }.thenByDescending { it.items.last().takenAt })
}

private fun MediaItem.isNear(other: MediaItem) = Duration.between(takenAt, other.takenAt).abs() <= SAME_OUTING

/** Received pictures and screenshots were not taken by the person: guessing a place for them would be wrong. */
val MediaItem.isFromCamera get() = folder.startsWith("DCIM/", ignoreCase = true) && !isScreenshot

/** The new date of each file when the first one, in time, moves to [first]: the others keep their distance to it. */
fun shiftedDates(items: List<MediaItem>, first: OffsetDateTime, zone: ZoneId): Map<MediaItem, OffsetDateTime> {
    val start = items.minOfOrNull { it.takenAt } ?: return emptyMap()
    return items.associateWith { (first.toInstant() + Duration.between(start, it.takenAt)).atZone(zone).toOffsetDateTime() }
}

/**
 * Android dates a file that says nothing by its last writing. Editing its place would then move it to today:
 * the date shown until now is written along with it.
 */
fun DetailsChange.pinning(item: MediaItem, current: Details, zone: ZoneId): DetailsChange =
    if (date == Change.Keep && current.date == null) copy(date = Change.To(item.takenAt.atZone(zone).toOffsetDateTime())) else this
