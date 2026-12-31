package fr.bajou.core.media

import java.time.Duration
import java.time.Instant

enum class MediaKind { Photo, Video }

/**
 * Identifies a file across app restarts.
 *
 * Android can hand out an id again after its media database is rebuilt. The name and the date added are there so
 * that a remembered "discard" can never land on another file: when in doubt, the file simply has to be sorted again.
 * The size is left out because compression changes it.
 */
data class MediaKey(val id: Long, val name: String, val addedAt: Instant)

/** A photo or video of the phone, as described by the system index. */
data class MediaItem(
    val id: Long,
    val name: String,
    val kind: MediaKind,
    val sizeBytes: Long,
    val takenAt: Instant,
    val addedAt: Instant,
    /** Path below the shared storage, such as `Pictures/Screenshots/`. */
    val folder: String,
    val width: Int = 0,
    val height: Int = 0,
    val duration: Duration = Duration.ZERO,
    /** Last time the content changed. */
    val modifiedAt: Instant = addedAt,
) {
    val key = MediaKey(id, name, addedAt)

    /** In lower case, without the dot. */
    val extension get() = name.substringAfterLast('.', "").lowercase()
}
