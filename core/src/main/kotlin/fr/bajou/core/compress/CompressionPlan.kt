package fr.bajou.core.compress

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.triage.Verdict

/** Files worth compressing, heaviest gain first: a person who stops early already has most of the space. */
data class CompressionPlan(val items: List<MediaItem>, val before: Long, val after: Long) {
    val gain get() = before - after
}

/** Formats the engine can replace without changing the name of the file. */
fun canCompress(item: MediaItem): Boolean = item.name.substringAfterLast('.', "").lowercase() in
    if (item.kind == MediaKind.Photo) setOf("jpg", "jpeg") else setOf("mp4", "m4v")

/** Files that may be compressed: neither done already, nor about to be thrown away. */
fun compressible(items: List<MediaItem>, handled: Set<MediaKey>, verdicts: Map<MediaKey, Verdict>): List<MediaItem> =
    items.filter { canCompress(it) && it.key !in handled && verdicts[it.key] != Verdict.Discard }

/** [without] lists the files to leave alone: handled ones, and those about to be thrown away. */
fun plan(items: List<MediaItem>, settings: CompressionSettings, without: Set<MediaKey>): CompressionPlan {
    val worth = items.filter { canCompress(it) && it.key !in without }
        .map { it to estimate(it, settings).bytes }
        .filter { (item, after) -> after < item.sizeBytes }
        .sortedByDescending { (item, after) -> item.sizeBytes - after }
    return CompressionPlan(worth.map { it.first }, worth.sumOf { it.first.sizeBytes }, worth.sumOf { it.second })
}
