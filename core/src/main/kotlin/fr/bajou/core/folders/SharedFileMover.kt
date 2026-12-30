package fr.bajou.core.folders

import fr.bajou.core.media.FilesInUse
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey

/**
 * Moves files next to the other parts of the app. A file being compressed or edited stays where it is.
 * A move can change the key of a file: [onNewKey] lets the others follow it, or they would take it for a new one.
 */
class SharedFileMover(
    private val mover: FileMover, private val inUse: FilesInUse, private val onNewKey: suspend (old: MediaKey, new: MediaKey) -> Unit,
) : FileMover {
    override suspend fun move(item: MediaItem, folder: String): MediaItem? = inUse.use(item.key) {
        // Wrapped, as `use` keeps null for a file that is not free.
        listOfNotNull(mover.move(item, folder)?.also { if (it.key != item.key) onNewKey(item.key, it.key) })
    }?.singleOrNull()
}
