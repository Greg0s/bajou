package fr.bajou.data.compress

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import fr.bajou.core.compress.OriginalReplacer
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.data.uri
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Rewrites a file in place, once its original is safe in the system trash.
 *
 * In place, the file keeps its id: albums, favorites and the decisions about it stay valid, and Android asks its question once,
 * before the work starts, so the rest can happen in the background. The copy in the trash belongs to the app, which can
 * therefore put it back or delete it without another question.
 *
 * A note on disk covers the short moment when the file is being rewritten. If the app dies there, [recover] puts the original back.
 */
class MediaReplacer(private val context: Context) : OriginalReplacer {
    private val resolver = context.contentResolver
    private val note = File(context.filesDir, "replacing")

    /** Addresses of the originals in the trash, one per line. */
    private val keptList = File(context.filesDir, "kept-originals")

    override suspend fun replace(item: MediaItem, lighter: File) = withContext(Dispatchers.IO) {
        val row = read(item.uri()) ?: throw SkippedException(SkipReason.Unreadable, "gone")
        // A file edited since the plan was made is not the one that was compressed.
        if (row.bytes != item.sizeBytes) throw SkippedException(SkipReason.Failed, "changed meanwhile")
        val path = File(row.path)
        // Without a date inside the file, the gallery uses this one. Trying before anything is written costs nothing.
        if (!restoreTime(path, row.modifiedMillis) && !row.dated) throw SkippedException(SkipReason.WouldLose, "date")
        if (freeBytes() < item.sizeBytes + MARGIN) {
            throw SkippedException(SkipReason.NotEnoughSpace, "no room to keep the original")
        }

        val kept = keepOriginal(item, row)
        try {
            note.writeSynced("${item.uri()}\n$kept\n${row.modifiedMillis}")
            write(item.uri()) { lighter.inputStream() }
            if (!hash { resolver.openInputStream(item.uri()) }.contentEquals(hash { lighter.inputStream() })) throw IOException("written file differs")
        } catch (e: Exception) {
            putBack(item.uri(), kept, row.modifiedMillis)
            throw SkippedException(SkipReason.Failed, e.toString())
        }
        note.delete()
        restoreTime(path, row.modifiedMillis)
        MediaScannerConnection.scanFile(context, arrayOf(row.path), null, null)
    }

    override suspend fun recover() = withContext(Dispatchers.IO) {
        if (!note.exists()) return@withContext
        val lines = note.readLines()
        // An unfinished note was cut before the file was touched.
        if (lines.size == 3) putBack(Uri.parse(lines[0]), Uri.parse(lines[1]), lines[2].toLong()) else { note.delete(); Unit }
    }

    override suspend fun keptBytes() = withContext(Dispatchers.IO) { kept().sumOf { it.second } }

    override suspend fun deleteKept() = withContext(Dispatchers.IO) {
        // A replacement in progress still needs its original.
        if (note.exists()) recover()
        kept().filter { (uri, _) -> runCatching { resolver.delete(uri, null, null) }.getOrDefault(0) > 0 }.sumOf { it.second }
            .also { if (kept().isEmpty()) keptList.delete() }
    }

    private class Row(val path: String, val type: String, val folder: String, val bytes: Long, val modifiedMillis: Long, val dated: Boolean)

    private fun read(uri: Uri): Row? {
        val columns = arrayOf(MediaColumns.DATA, MediaColumns.RELATIVE_PATH, MediaColumns.SIZE, MediaColumns.DATE_MODIFIED, MediaColumns.DATE_TAKEN, MediaColumns.MIME_TYPE)
        return resolver.query(uri, columns, null, null)?.use {
            if (it.moveToFirst()) Row(it.getString(0), it.getString(5), it.getString(1).orEmpty(), it.getLong(2), it.getLong(3) * 1000, it.getLong(4) > 0) else null
        }
    }

    override suspend fun addCopy(item: MediaItem, lighter: File) = withContext(Dispatchers.IO) {
        val row = read(item.uri()) ?: throw SkippedException(SkipReason.Unreadable, "gone")
        if (row.bytes != item.sizeBytes) throw SkippedException(SkipReason.Failed, "changed meanwhile")
        if (freeBytes() < lighter.length() + MARGIN) throw SkippedException(SkipReason.NotEnoughSpace, "no room for a copy")
        val uri = insert(item, row, "${item.name.substringBeforeLast('.')}-bajou.${item.name.substringAfterLast('.')}")
        try {
            write(uri) { lighter.inputStream() }
            if (!hash { resolver.openInputStream(uri) }.contentEquals(hash { lighter.inputStream() })) throw IOException("written copy differs")
            if (resolver.update(uri, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null) != 1) throw IOException("copy refused")
            // Android gave the file its final name just now.
            val path = File(read(uri)?.path ?: throw IOException("copy lost"))
            // Without a date inside the file, the gallery uses this one.
            if (!restoreTime(path, row.modifiedMillis) && !row.dated) throw SkippedException(SkipReason.WouldLose, "date")
            MediaScannerConnection.scanFile(context, arrayOf(path.path), null, null)
            resolver.query(uri, arrayOf(MediaColumns.DISPLAY_NAME, MediaColumns.DATE_ADDED), null, null)!!.use {
                it.moveToFirst()
                MediaKey(ContentUris.parseId(uri), it.getString(0), Instant.ofEpochSecond(it.getLong(1)))
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e as? SkippedException ?: SkippedException(if (freeBytes() < MARGIN) SkipReason.NotEnoughSpace else SkipReason.Failed, e.toString())
        }
    }

    /** A new empty file in the folder of [item], hidden from other apps until it is ready. */
    private fun insert(item: MediaItem, row: Row, name: String): Uri {
        val video = item.kind == MediaKind.Video
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, name)
            put(MediaColumns.MIME_TYPE, row.type)
            put(MediaColumns.IS_PENDING, 1)
        }
        fun insert(folder: String) = resolver.insert(collection, ContentValues(values).apply { put(MediaColumns.RELATIVE_PATH, folder) })
        // Android only lets apps add pictures under a few top folders.
        return try { insert(row.folder) } catch (_: IllegalArgumentException) { insert(if (video) "Movies/$FALLBACK" else "Pictures/$FALLBACK") }
            ?: throw SkippedException(SkipReason.Failed, "no place for a new file")
    }

    /** Copies the original next to itself, straight into the trash, and reads the copy back. */
    private fun keepOriginal(item: MediaItem, row: Row): Uri {
        val uri = insert(item, row, item.name)
        try {
            val original = MediaStore.setRequireOriginal(item.uri())
            write(uri) { resolver.openInputStream(original) }
            if (!hash { resolver.openInputStream(uri) }.contentEquals(hash { resolver.openInputStream(original) })) throw IOException("kept copy differs")
            val trash = ContentValues().apply { put(MediaColumns.IS_PENDING, 0); put(MediaColumns.IS_TRASHED, 1) }
            if (resolver.update(uri, trash, null, null) != 1) throw IOException("trash refused")
            keptList.appendText("$uri\n")
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw SkippedException(if (freeBytes() < MARGIN) SkipReason.NotEnoughSpace else SkipReason.Failed, e.toString())
        }
    }

    /** The original goes back in its place. If Android no longer allows it, it comes out of the trash instead. */
    private fun putBack(uri: Uri, kept: Uri, modifiedMillis: Long) {
        val restored = runCatching {
            write(uri) { resolver.openInputStream(kept) }
            check(hash { resolver.openInputStream(MediaStore.setRequireOriginal(uri)) }.contentEquals(hash { resolver.openInputStream(kept) }))
            read(uri)?.let { restoreTime(File(it.path), modifiedMillis) }
        }.isSuccess
        if (restored) resolver.delete(kept, null, null)
        else resolver.update(kept, ContentValues().apply { put(MediaColumns.IS_TRASHED, 0) }, null, null)
        note.delete()
    }

    /**
     * Originals still in the trash, with their weight. Being listed is not enough: Android can give an old address to another file,
     * so it must also belong to the app and be in the trash.
     */
    private fun kept(): List<Pair<Uri, Long>> {
        if (!keptList.exists()) return emptyList()
        val listed = keptList.readLines().toSet()
        val query = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaColumns.OWNER_PACKAGE_NAME} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(context.packageName))
        }
        return listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).flatMap { base ->
            resolver.query(base, arrayOf(MediaColumns._ID, MediaColumns.SIZE), query, null)?.use { c ->
                List(c.count) { c.moveToPosition(it); ContentUris.withAppendedId(base, c.getLong(0)) to c.getLong(1) }
            }.orEmpty()
        }.filter { (uri, _) -> "$uri" in listed }
    }

    private fun write(uri: Uri, source: () -> InputStream?) {
        val file = resolver.openFileDescriptor(uri, "rwt") ?: throw IOException("cannot write $uri")
        file.use { target ->
            val out = FileOutputStream(target.fileDescriptor)
            (source() ?: throw IOException("cannot read")).use { it.copyTo(out, 1 shl 20) }
            out.fd.sync()
        }
    }

    private fun hash(source: () -> InputStream?): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        (source() ?: throw IOException("cannot read")).use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest()
    }

    private fun restoreTime(path: File, millis: Long) = path.setLastModified(millis) && path.lastModified() / 1000 == millis / 1000

    private fun freeBytes() = StatFs(Environment.getExternalStorageDirectory().path).availableBytes

    private fun File.writeSynced(text: String) = FileOutputStream(this).use { it.write(text.toByteArray()); it.fd.sync() }

    private companion object {
        const val MARGIN = 100_000_000L
        const val FALLBACK = "Bajou/"
    }
}
