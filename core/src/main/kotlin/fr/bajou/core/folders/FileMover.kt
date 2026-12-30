package fr.bajou.core.folders

import fr.bajou.core.media.MediaItem

fun interface FileMover {
    /**
     * Moves one file, with its content and dates, and without ever replacing another file.
     * Returns the file as read again at its new place, or null when it did not arrive there whole.
     * Its name can change when the folder already had a file with that name, and its id when it came from another app's folder.
     */
    suspend fun move(item: MediaItem, folder: String): MediaItem?
}
