package fr.bajou.data

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.testing.photo
import fr.bajou.data.compress.MediaReplacer
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowStatFs

/** Stops the app at every moment of a replacement: a whole version of the photo must always be left. */
@RunWith(AndroidJUnit4::class)
class MediaReplacerCrashTest {
    private class Killed : Error()

    /** The photo library of a phone, reduced to what a replacement asks. */
    class Library : ContentProvider() {
        class Entry(val file: File, var trashed: Boolean = false, var pending: Boolean = false, var locked: Boolean = false, var undated: Boolean = false)

        val entries = sortedMapOf<Long, Entry>()

        /** The app dies right after this many calls. */
        var callsLeft = Int.MAX_VALUE
        private fun <T> call(work: () -> T): T = work().also { if (--callsLeft == 0) throw Killed() }

        override fun onCreate() = true
        override fun getType(uri: Uri) = "image/jpeg"
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = call {
            val entry = entries[ContentUris.parseId(uri)] ?: throw FileNotFoundException("$uri")
            if (entry.locked && 'w' in mode) throw SecurityException("no agreement")
            ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.parseMode(mode))
        }

        override fun query(uri: Uri, columns: Array<String>?, args: Bundle?, signal: CancellationSignal?) = call {
            val id = uri.lastPathSegment!!.toLongOrNull()
            val match = args?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED) ?: 0
            MatrixCursor(columns!!).apply {
                for ((key, entry) in entries) {
                    if (id != null && key != id || id == null && "video" in "$uri") continue
                    if (match == MediaStore.MATCH_ONLY && !entry.trashed) continue
                    addRow(columns.map {
                        when (it) {
                            MediaColumns._ID -> key
                            MediaColumns.DATA -> if (entry.locked) "/refused" else entry.file.path
                            MediaColumns.DATE_TAKEN -> if (entry.undated) 0L else 1_700_000_000_000L
                            MediaColumns.SIZE -> entry.file.length()
                            MediaColumns.RELATIVE_PATH -> "DCIM/Camera/"
                            MediaColumns.MIME_TYPE -> "image/jpeg"
                            else -> 1_700_000_000L
                        }
                    })
                }
            }
        }

        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?) = query(uri, columns, null, null)
        override fun insert(uri: Uri, values: ContentValues?): Uri = call {
            val id = entries.lastKey() + 1
            entries[id] = Entry(File(context!!.filesDir, "media-$id").apply { createNewFile() }, pending = true)
            ContentUris.withAppendedId(uri, id)
        }
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = call {
            val entry = entries[ContentUris.parseId(uri)]
            values!!.getAsInteger(MediaColumns.IS_TRASHED)?.let { entry?.trashed = it == 1 }
            values.getAsInteger(MediaColumns.IS_PENDING)?.let { entry?.pending = it == 1 }
            if (entry == null) 0 else 1
        }
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = call { if (entries.remove(ContentUris.parseId(uri))?.file?.delete() == true) 1 else 0 }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val library = Robolectric.setupContentProvider(Library::class.java, MediaStore.AUTHORITY)
    private val original = ByteArray(50_000) { (it * 7).toByte() }
    private val light = ByteArray(9_000) { (it * 3).toByte() }
    private val lighter = File(context.cacheDir, "lighter").apply { writeBytes(light) }
    private val note = File(context.filesDir, "replacing")
    private val item = photo(1).copy(sizeBytes = original.size.toLong())
    private val replacer get() = MediaReplacer(context)

    @Before fun aPhoto() {
        ShadowStatFs.registerStats(Environment.getExternalStorageDirectory(), 1_000_000, 900_000, 900_000)
        restart()
    }

    /** The phone as it was before anything happened. */
    private fun restart() {
        note.delete()
        library.entries.clear()
        library.callsLeft = Int.MAX_VALUE
        library.entries[1] = Library.Entry(File(context.filesDir, "media-1").apply { writeBytes(original) })
    }

    private fun content() = library.entries.getValue(1).file.readBytes()
    private fun isWhole(bytes: ByteArray) = bytes.contentEquals(original) || bytes.contentEquals(light)

    /** Runs [afterwards] once for each moment where the app can be killed during a replacement. */
    private fun atEveryMoment(afterwards: (moment: String) -> Unit) {
        var moment = 1
        while (true) {
            restart()
            library.callsLeft = moment
            val killed = try { runBlocking { replacer.replace(item, lighter) }; false } catch (_: Killed) { true }
            library.callsLeft = Int.MAX_VALUE
            if (!killed) break
            afterwards("killed after call $moment")
            moment++
        }
        assertArrayEquals(light, content())
        assertTrue("only $moment moments", moment > 8)
    }

    @Test fun thePhotoIsWholeAfterTheNextStart() = atEveryMoment {
        runBlocking { replacer.recover() }
        assertTrue(it, isWhole(content()))
        assertFalse(it, note.exists())
    }

    @Test fun anEmptiedTrashNeverEmptiesThePhoto() = atEveryMoment {
        val left = content()
        library.entries.values.removeAll { entry -> entry.trashed }
        runBlocking { replacer.recover() }
        assertArrayEquals(it, left, content())
        assertFalse("$it: compression is not blocked", note.exists())
    }

    @Test fun withoutTheAgreementTheOriginalLeavesTheTrash() = atEveryMoment {
        library.entries.getValue(1).locked = true // As after the phone restarted.
        runBlocking { replacer.recover() }
        assertTrue(it, isWhole(content()) || library.entries.values.any { entry -> !entry.trashed && entry.file.readBytes().contentEquals(original) })

        library.entries.getValue(1).locked = false // The person agreed.
        runBlocking { replacer.recover() }
        assertTrue("$it, then allowed", isWhole(content()))
        assertFalse("$it, then allowed", note.exists())
        assertTrue("$it: no second copy in the gallery", library.entries.values.count { entry -> !entry.trashed && !entry.pending } == 1)
    }

    /** Seen on a Pixel 9: the agreement goes with the app, and the date of the file could no longer be given back. */
    @Test fun aPhotoWithoutADateInsideNeverLosesTheOneOfItsFile() = atEveryMoment {
        library.entries.getValue(1).run { locked = true; undated = true; file.setLastModified(1_800_000_000_000) }
        val untouched = content().contentEquals(original)
        runBlocking { replacer.recover() }
        assertTrue("$it: said", untouched || note.exists())
        library.entries.getValue(1).locked = false
        runBlocking { replacer.recover() }
        assertTrue(it, isWhole(content()))
        if (!untouched) assertEquals(it, 1_700_000_000L, library.entries.getValue(1).file.lastModified() / 1000)
    }

    @Test fun aRepairCutShortIsDoneAgain() = atEveryMoment { moment ->
        for (calls in 1..12) {
            library.callsLeft = calls
            try { runBlocking { replacer.recover() } } catch (_: Killed) { }
        }
        library.callsLeft = Int.MAX_VALUE
        runBlocking { replacer.recover() }
        assertTrue(moment, isWhole(content()))
    }

    @Test fun freeingSpaceFirstRepairsWhatWasCut() = atEveryMoment {
        runBlocking { replacer.deleteKept() }
        assertTrue(it, isWhole(content()))
    }

    /** Notes of former versions do not say what the lighter file was. */
    @Test fun aFormerNoteWithoutItsOriginalChangesNothing() {
        note.writeText("${item.uri()}\n${ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 99)}\n1700000000000")
        runBlocking { replacer.recover() }
        assertArrayEquals(original, content())
        assertFalse(note.exists())
    }

    @Test fun aNoteStillNeededIsNeverReplaced() {
        note.writeText("something")
        assertThrows(SkippedException::class.java) { runBlocking { replacer.replace(item, lighter) } }
        assertArrayEquals(original, content())
        assertEquals("something", note.readText())
    }
}
