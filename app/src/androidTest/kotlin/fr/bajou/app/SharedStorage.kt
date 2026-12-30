package fr.bajou.app

import android.media.MediaScannerConnection
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Changes the phone's files as the shell, so that they do not belong to the app, like the ones of the camera. */
object SharedStorage {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** Commands are not read by a shell: quotes and spaces cannot be escaped. */
    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private fun scan(path: String): Boolean {
        val found = CountDownLatch(1)
        MediaScannerConnection.scanFile(instrumentation.targetContext, arrayOf(path), null) { _, uri -> if (uri != null) found.countDown() }
        return found.await(20, TimeUnit.SECONDS)
    }

    fun addPhoto(folder: String, name: String, bytes: ByteArray) {
        val source = File(instrumentation.targetContext.getExternalFilesDir(null), name).apply { writeBytes(bytes) }
        shell("mkdir -p /sdcard/$folder")
        shell("cp $source /sdcard/$folder$name")
        assertTrue("$folder$name not indexed", scan("/sdcard/$folder$name"))
    }

    /** Fails at once, and names the files another test left behind, for the tests that count what is on the phone. */
    fun assertNoPhoto() = assertEquals("photos left by another test", emptyList<String>(), names())

    private fun names(): List<String> {
        val columns = arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME)
        return instrumentation.targetContext.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns, null, null, null)!!
            .use { c -> List(c.count) { c.moveToPosition(it); c.getString(0) + c.getString(1) } }
    }

    /** Files of the shared camera folder, which other tests use too. */
    fun deletePhotos(uris: Collection<Uri>) { for (uri in uris) shell("content delete --uri $uri") }

    /** Only for folders created by a test: everything in them goes. */
    fun deleteFolders(vararg folders: String) {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val resolver = instrumentation.targetContext.contentResolver
        for (folder in folders) {
            fun ids() = resolver.query(images, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("$folder%"), null)!!
                .use { c -> List(c.count) { c.moveToPosition(it); c.getLong(0) } }
            for (id in ids()) shell("content delete --uri $images/$id")
            shell("rm -rf /sdcard/$folder")
            assertEquals("$folder still has photos", emptyList<Long>(), ids())
        }
    }
}
