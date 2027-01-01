package fr.bajou.core.compress

import fr.bajou.core.media.MediaKind

/** Folders where lighter files go, written like `MediaItem.folder`. Null means the folder of the original. */
data class Outputs(val photos: String? = null, val videos: String? = null) {
    fun of(kind: MediaKind) = if (kind == MediaKind.Video) videos else photos
    fun with(kind: MediaKind, folder: String?) = if (kind == MediaKind.Video) copy(videos = folder) else copy(photos = folder)
}
