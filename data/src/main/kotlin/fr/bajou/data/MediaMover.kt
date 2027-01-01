package fr.bajou.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Log
import fr.bajou.core.folders.FileMover
import fr.bajou.core.folders.belongsToAnApp
import fr.bajou.core.folders.sameFolder
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Moves files by renaming them through Android, which keeps their id, their content and their dates.
 * Android refuses that for files in another app's folder: those are copied, and the original goes last.
 * The person must first accept `MediaRequests.edit`: without it, nothing moves.
 */
class MediaMover(context: Context) : FileMover {
    private val resolver = context.contentResolver

    override suspend fun move(item: MediaItem, folder: String): MediaItem? = withContext(Dispatchers.IO) {
        try {
            when {
                sameFolder(item.folder, folder) -> resolver.mediaItems(item.id).singleOrNull()
                belongsToAnApp(item.folder) -> takeOut(item, folder)
                else -> rename(item, folder)
            }
        } catch (e: SecurityException) { // The person refused.
            failed(e)
        } catch (e: UnsupportedOperationException) { // The place of the photo is hidden from the app, and would be lost.
            failed(e)
        } catch (e: IllegalArgumentException) { // Android does not accept this file in this folder.
            failed(e)
        } catch (e: IllegalStateException) {
            failed(e)
        } catch (e: IOException) {
            failed(e)
        }
    }

    private fun failed(e: Exception): MediaItem? {
        Log.w("Bajou", "File not moved", e)
        return null
    }

    private fun rename(item: MediaItem, folder: String): MediaItem? {
        resolver.update(item.uri(), ContentValues().apply { put(MediaColumns.RELATIVE_PATH, folder) }, null)
        val size = resolver.openFileDescriptor(item.uri(), "r")?.use { it.statSize }
        return resolver.mediaItems(item.id).singleOrNull()?.takeIf { sameFolder(it.folder, folder) && size == item.sizeBytes }
    }

    /** The original is deleted only once the copy has been read again, is identical and has the same date. */
    private fun takeOut(item: MediaItem, folder: String): MediaItem? {
        val original = MediaStore.setRequireOriginal(item.uri())
        val collection = if (item.kind == MediaKind.Video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val copy = checkNotNull(
            resolver.insert(
                collection,
                ContentValues().apply {
                    put(MediaColumns.DISPLAY_NAME, item.name)
                    put(MediaColumns.MIME_TYPE, resolver.getType(item.uri()))
                    put(MediaColumns.RELATIVE_PATH, folder)
                    put(MediaColumns.IS_PENDING, 1)
                },
            ),
        ) { "No place for the copy" }
        var done = false
        try {
            val written = ParcelFileDescriptor.AutoCloseOutputStream(checkNotNull(resolver.openFileDescriptor(copy, "w"))).use { out ->
                // On the disk for good before the original goes: a power cut would take both.
                checkNotNull(resolver.openInputStream(original)).use { it.digest(out::write) }.also { out.fd.sync() }
            }
            // Without a date inside, as in messaging apps, the date of the file is the only one there is.
            check(File(resolver.text(copy, MediaColumns.DATA)).setLastModified(resolver.text(item.uri(), MediaColumns.DATE_MODIFIED).toLong() * 1_000)) { "Date not kept" }
            resolver.update(copy, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null)

            val moved = resolver.mediaItems(copy.lastPathSegment!!.toLong()).singleOrNull()
            val same = moved != null && sameFolder(moved.folder, folder) && moved.sizeBytes == item.sizeBytes && moved.takenAt == item.takenAt &&
                checkNotNull(resolver.openInputStream(MediaStore.setRequireOriginal(copy))).use { it.digest() }.contentEquals(written)
            check(same) { "The copy differs: $moved" }
            done = resolver.delete(item.uri(), null) == 1
            return moved.takeIf { done }
        } finally {
            if (!done) resolver.delete(copy, null)
        }
    }

    private fun InputStream.digest(alsoWrite: (ByteArray, Int, Int) -> Unit = { _, _, _ -> }): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val count = read(buffer)
            if (count < 0) return digest.digest()
            digest.update(buffer, 0, count)
            alsoWrite(buffer, 0, count)
        }
    }

    private fun ContentResolver.text(uri: Uri, column: String): String =
        checkNotNull(query(uri, arrayOf(column), null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }) { "$column is missing" }
}
