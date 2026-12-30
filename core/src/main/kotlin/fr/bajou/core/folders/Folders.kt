package fr.bajou.core.folders

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.isScreenshot
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A folder of the phone. [path] is written like `MediaItem.folder`: `Pictures/Famille/`. */
data class Folder(
    val path: String,
    /** Latest first. Empty for a folder the person has just created. */
    val items: List<MediaItem>,
    /** Files nobody has decided about yet. */
    val unsorted: Int,
) {
    val name = folderName(path)
}

/** A kept file waiting to be moved to [folder]. */
data class Move(val item: MediaItem, val folder: String)

/** Where photos and videos are. Computed from the files present, like the overview. */
data class Folders(
    /** Folders the person chose, by name. */
    val mine: List<Folder>,
    /** Screenshots, or null when there are none outside [mine]. */
    val screenshots: Folder?,
    val oldScreenshots: Int,
    /** Folders with unsorted files, fullest first. */
    val toSort: List<Folder>,
    /** Two folders or more holding only a few files each. */
    val small: List<Folder>,
    /** The camera, then everything already sorted. */
    val others: List<Folder>,
    /** Files put in a folder while sorting, and not moved yet. */
    val planned: List<Move>,
) {
    fun find(path: String): Folder? =
        (mine + listOfNotNull(screenshots) + toSort + small + others).firstOrNull { sameFolder(it.path, path) }
}

const val SMALL_FOLDER_ITEMS = 5
private const val OLD_SCREENSHOT_MONTHS = 6L
private const val MAX_NAME_LENGTH = 60

fun folderName(path: String) = path.trimEnd('/').substringAfterLast('/')

/** Android's shared storage ignores case. */
fun sameFolder(a: String, b: String) = folderId(a) == folderId(b)

internal fun folderId(path: String) = path.trim('/').lowercase()

/**
 * Path of a new folder called [name], or null when the name cannot be used.
 * `Pictures` because Android accepts both photos and videos there, and other galleries show it.
 */
fun newFolderPath(name: String): String? {
    val clean = Normalizer.normalize(name, Normalizer.Form.NFC).trim()
    val usable = clean.length in 1..MAX_NAME_LENGTH && !clean.startsWith('.') && !clean.endsWith('.') &&
        clean.none { it in "/\\:*?\"<>|" || it.isISOControl() }
    return if (usable) "Pictures/$clean/" else null
}

/** Whether Android lets an app move both photos and videos into [path]. */
fun canReceive(path: String) = path.trimEnd('/').split('/').let { it.size > 1 && it[0].lowercase() in setOf("pictures", "dcim") }

fun isCamera(path: String) = Regex("dcim(/camera|/\\d{3}[^/]*)?").matches(folderId(path))

/** Files that belong to another app, such as a messaging app that shows them in its conversations. */
fun belongsToAnApp(path: String) = folderId(path).startsWith("android/media/")

fun folders(
    items: List<MediaItem>, verdicts: Map<MediaKey, Verdict>, mine: Set<String>, plans: Map<MediaKey, String>, now: Instant, zone: ZoneId = ZoneOffset.UTC,
): Folders {
    val byFolder = items.groupBy { folderId(it.folder) }
    fun folder(path: String, files: List<MediaItem>) =
        Folder(path, files.sortedWith(compareByDescending(MediaItem::takenAt).thenByDescending(MediaItem::id)), files.count { it.key !in verdicts })

    val chosen = mine.mapTo(HashSet(), ::folderId)
    val byName = compareBy<Folder, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.path }
    val elsewhere = byFolder.filterKeys { it !in chosen }.values
    val (shots, rest) = elsewhere.partition { it.first().isScreenshot }
    val (camera, apps) = rest.map { folder(it.first().folder, it) }.partition { isCamera(it.path) }
    val small = apps.filter { it.items.size <= SMALL_FOLDER_ITEMS }.takeIf { it.size > 1 }.orEmpty()
    val (toSort, sorted) = (apps - small.toSet()).partition { it.unsorted > 0 }
    val screenshots = shots.flatten()
    val old = now.atZone(zone).minusMonths(OLD_SCREENSHOT_MONTHS).toInstant()
    return Folders(
        mine = mine.map { path -> folder(path, byFolder[folderId(path)].orEmpty()) }.sortedWith(byName),
        screenshots = if (screenshots.isEmpty()) null else folder(shots.maxBy { it.size }.first().folder, screenshots),
        oldScreenshots = screenshots.count { it.takenAt < old },
        toSort = toSort.sortedWith(compareByDescending<Folder> { it.unsorted }.then(byName)),
        small = small.sortedWith(byName),
        others = camera.sortedByDescending { it.items.size } + sorted.sortedWith(byName),
        // A file taken back or discarded since keeps its plan, but does not follow it.
        planned = items.mapNotNull { item ->
            plans[item.key]?.takeIf { verdicts[item.key] == Verdict.Keep && !sameFolder(it, item.folder) }?.let { Move(item, it) }
        },
    )
}
