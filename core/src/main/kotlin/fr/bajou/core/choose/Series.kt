package fr.bajou.core.choose

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import java.time.Duration

/** Near-identical photos, oldest first. At least two. */
data class Series(val photos: List<MediaItem>) {
    init { require(photos.size > 1) }
    val keys: Set<MediaKey> = photos.mapTo(LinkedHashSet()) { it.key }
}

/** Longer than this between two photos, they were not taken for the same picture. */
private val PAUSE: Duration = Duration.ofSeconds(60)
private val BURST: Duration = Duration.ofSeconds(5)

/** Photos taken close enough in time to be worth comparing, latest group first. Everything else is never even read. */
internal fun sittings(items: List<MediaItem>): List<List<MediaItem>> {
    val photos = items.filter { it.kind == MediaKind.Photo && !it.isScreenshot }.sortedWith(compareBy(MediaItem::takenAt, MediaItem::id))
    val groups = mutableListOf<MutableList<MediaItem>>()
    for (photo in photos) {
        val latest = groups.lastOrNull()
        if (latest != null && Duration.between(latest.last().takenAt, photo.takenAt) <= PAUSE) latest += photo else groups += mutableListOf(photo)
    }
    return groups.filter { it.size > 1 }.asReversed()
}

/** Scenes a person goes back and forth between within a minute. */
private const val SCENES = 8

/**
 * Splits a sitting into series. A photo without a print could not be read, and joins none.
 * A photo is only compared with the latest [SCENES]: thousands of files copied to the phone at once share one date, and
 * comparing each one with all the others would take minutes. [onEach] runs before each photo, to stop halfway.
 */
internal fun series(sitting: List<MediaItem>, prints: Map<MediaKey, Thumbprint>, onEach: () -> Unit = {}): List<Series> {
    val all = mutableListOf<MutableList<MediaItem>>()
    // The scene seen last comes last.
    val open = ArrayDeque<MutableList<MediaItem>>()
    for (photo in sitting) {
        onEach()
        val print = prints[photo.key] ?: continue
        val (home, _) = open.mapNotNull { group ->
            // The scene drifts along a long series: the latest photos say best what it looks like now.
            val likeness = group.takeLast(3).maxOf { other -> match(photo, print, other, prints.getValue(other.key)) }
            if (likeness > 0) group to likeness else null
        }.maxByOrNull { it.second } ?: (null to 0f)
        val scene = home ?: mutableListOf<MediaItem>().also { all += it }
        scene += photo
        // By identity: comparing the contents of two lists would be long.
        open.removeAll { it === scene }
        open.addLast(scene)
        if (open.size > SCENES) open.removeFirst()
    }
    return all.filter { it.size > 1 }.map(::Series).asReversed()
}

/** How alike two photos are, or 0 when they are not of the same series. */
private fun match(photo: MediaItem, print: Thumbprint, other: MediaItem, otherPrint: Thumbprint): Float {
    val gap = Duration.between(other.takenAt, photo.takenAt)
    if (gap > PAUSE) return 0f
    val likeness = print.likeness(otherPrint)
    return if (likeness >= if (gap <= BURST) 0.65f else 0.75f) likeness else 0f
}

/** Screens of one app all look alike, and have their own lot. */
private val MediaItem.isScreenshot get() = folder.split('/').any { it.equals("Screenshots", ignoreCase = true) }
