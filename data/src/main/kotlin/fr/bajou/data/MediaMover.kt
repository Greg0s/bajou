package fr.bajou.data

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore.MediaColumns
import fr.bajou.core.folders.FileMover
import fr.bajou.core.folders.sameFolder
import fr.bajou.core.media.MediaItem
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Moves files by renaming them through Android, which keeps their id, their content and their dates.
 * The person must first accept `MediaRequests.edit`: without it, nothing moves.
 */
class MediaMover(context: Context) : FileMover {
    private val resolver = context.contentResolver

    override suspend fun move(item: MediaItem, folder: String): MediaItem? = withContext(Dispatchers.IO) {
        try {
            if (!sameFolder(item.folder, folder)) {
                resolver.update(item.uri(), ContentValues().apply { put(MediaColumns.RELATIVE_PATH, folder) }, null)
            }
            val size = resolver.openFileDescriptor(item.uri(), "r")?.use { it.statSize }
            resolver.mediaItems(item.id).singleOrNull()?.takeIf { sameFolder(it.folder, folder) && size == item.sizeBytes }
        } catch (_: SecurityException) { // The person refused.
            null
        } catch (_: IllegalArgumentException) { // Android does not accept this file in this folder.
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IOException) {
            null
        }
    }
}
