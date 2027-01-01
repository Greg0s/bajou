package fr.bajou.data

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.data.compress.DeviceCompressionEngine
import fr.bajou.data.compress.MediaReplacer
import fr.bajou.data.testing.addMedia
import fr.bajou.data.testing.grantMedia
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaReplacerTest {
    @get:Rule val permissions = grantMedia()
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val replacer = MediaReplacer(context)
    private val lighter = File(context.cacheDir, "lighter")
    private val note = File(context.filesDir, "replacing")

    @Before @After fun clean() = runBlocking { note.delete(); replacer.deleteKept(); lighter.delete(); Unit }

    private fun bytes(uri: Uri) = resolver.openInputStream(MediaStore.setRequireOriginal(uri))!!.use { it.readBytes() }
    private fun column(item: MediaItem, name: String) =
        resolver.query(item.uri(), arrayOf(name), null, null)!!.use { if (it.moveToFirst()) it.getString(0) else null }

    private fun scan(path: String) {
        val scanned = CountDownLatch(1)
        MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, _ -> scanned.countDown() }
        assertTrue("$path not scanned", scanned.await(20, TimeUnit.SECONDS))
    }

    private fun check(asset: String, kind: MediaKind) = runBlocking {
        val item = addMedia(asset, kind)
        val original = bytes(item.uri())
        scan(column(item, MediaColumns.DATA)!!) // Files of a real library are indexed long before they are compressed.
        val before = listOf(MediaColumns.DATE_TAKEN, MediaColumns.DATE_ADDED, MediaColumns.DATE_MODIFIED, MediaColumns.DATA).associateWith { column(item, it) }
        val done = DeviceCompressionEngine(context).compress(item, CompressionSettings.Light, lighter)
        replacer.replace(item, lighter)

        assertArrayEquals(lighter.readBytes(), bytes(item.uri()))
        Thread.sleep(2_000) // Android indexes the new content on its own.
        assertEquals(done.bytes.toString(), column(item, MediaColumns.SIZE))
        for ((name, value) in before) assertEquals(name, value, column(item, name))
        assertFalse(note.exists())
        assertEquals("the original waits in the trash", original.size.toLong(), replacer.keptBytes())
        assertEquals(original.size.toLong(), replacer.deleteKept())
        assertEquals(0L, replacer.keptBytes())
        assertArrayEquals(lighter.readBytes(), bytes(item.uri()))
    }

    @Test fun replacesAPhotoAndKeepsItsPlaceInTheLibrary() = check("photo.jpg", MediaKind.Photo)
    @Test fun replacesAScreenshotAndKeepsItsPlaceInTheLibrary() = check("screenshot.png", MediaKind.Photo)
    @Test fun replacesAVideoAndKeepsItsPlaceInTheLibrary() = check("video.mp4", MediaKind.Video)

    @Test fun replacesAnIPhoneVideoAndKeepsItsPlaceInTheLibrary() = check("iphone.mov", MediaKind.Video)

    @Test fun aCopyGoesNextToAnOriginalThatStays() = runBlocking {
        val item = addMedia("photo.jpg", MediaKind.Photo)
        val original = bytes(item.uri())
        scan(column(item, MediaColumns.DATA)!!)
        DeviceCompressionEngine(context).compress(item, CompressionSettings.Light, lighter)
        val copy = replacer.addCopy(item, lighter)

        Thread.sleep(2_000) // Android indexes the new file on its own.
        val added = item.copy(id = copy.id)
        assertEquals(item.name.replace(".jpg", "-bajou.jpg"), copy.name)
        assertArrayEquals(original, bytes(item.uri()))
        assertArrayEquals(lighter.readBytes(), bytes(added.uri()))
        for (name in listOf(MediaColumns.RELATIVE_PATH, MediaColumns.DATE_TAKEN, MediaColumns.DATE_MODIFIED)) assertEquals(name, column(item, name), column(added, name))
        assertEquals(copy.addedAt.epochSecond.toString(), column(added, MediaColumns.DATE_ADDED))
        assertEquals("nothing in the trash", 0L, replacer.keptBytes())
    }

    @Test fun aLighterFileCanChangeFolderAtOnce() = runBlocking {
        for ((asset, kind) in listOf("photo.jpg" to MediaKind.Photo, "video.mp4" to MediaKind.Video)) {
            val item = addMedia(asset, kind)
            scan(column(item, MediaColumns.DATA)!!)
            val dates = listOf(MediaColumns.DATE_TAKEN, MediaColumns.DATE_ADDED, MediaColumns.DATE_MODIFIED).associateWith { column(item, it) }
            DeviceCompressionEngine(context).compress(item, CompressionSettings.Light, lighter)
            replacer.replace(item, lighter)
            replacer.settle()
            val moved = MediaMover(context).move(item.copy(sizeBytes = lighter.length()), "Pictures/Bajou-output/")

            Thread.sleep(2_000) // A late reading of the old place must not remove the file from the library.
            assertEquals("same file for Android", item.id to item.name, moved?.id to moved?.name)
            assertEquals("Pictures/Bajou-output/", column(item, MediaColumns.RELATIVE_PATH))
            assertArrayEquals(lighter.readBytes(), bytes(item.uri()))
            for ((name, value) in dates) assertEquals(name, value, column(item, name))
            resolver.delete(item.uri(), null, null)
        }
    }

    @Test fun aCopyCanGoToAnotherFolder() = runBlocking {
        val item = addMedia("photo.jpg", MediaKind.Photo)
        scan(column(item, MediaColumns.DATA)!!)
        DeviceCompressionEngine(context).compress(item, CompressionSettings.Light, lighter)
        val copy = item.copy(id = replacer.addCopy(item, lighter, "Pictures/Bajou-output/").id)
        assertEquals("Pictures/Bajou-output/", column(copy, MediaColumns.RELATIVE_PATH))
        assertEquals(column(item, MediaColumns.DATE_MODIFIED), column(copy, MediaColumns.DATE_MODIFIED))
        resolver.delete(copy.uri(), null, null)
        Unit
    }

    /** The app died while writing: the file on the phone is broken, the note is still there. */
    @Test fun aCrashBringsTheOriginalBack() = runBlocking {
        val item = addMedia("photo.jpg", MediaKind.Photo)
        val original = bytes(item.uri())
        scan(column(item, MediaColumns.DATA)!!) // Android indexes the size late, and a file of another size is left alone.
        lighter.writeBytes(ByteArray(1000) { 1 })
        replacer.replace(item, lighter)
        val kept = File(context.filesDir, "kept-originals").readLines().last()
        resolver.openOutputStream(item.uri(), "rwt")!!.use { it.write(ByteArray(10)) }
        note.writeText("${item.uri()}\n$kept\n1723000000000")

        replacer.recover()
        assertArrayEquals(original, bytes(item.uri()))
        assertFalse(note.exists())
        assertEquals("no copy left behind", 0L, replacer.keptBytes())
    }

    @Test fun aFileChangedMeanwhileIsLeftAlone() = runBlocking {
        val item = addMedia("photo.jpg", MediaKind.Photo)
        lighter.writeBytes(ByteArray(1000))
        val error = runCatching { replacer.replace(item.copy(sizeBytes = item.sizeBytes + 1), lighter) }.exceptionOrNull()
        assertTrue("$error", error is SkippedException)
        assertEquals(item.sizeBytes, bytes(item.uri()).size.toLong())
        assertEquals(0L, replacer.keptBytes())
    }

    /** Messengers strip the date from photos: only the date of the file is left. */
    @Test fun aPhotoWithoutADateKeepsTheOneOfItsFile() = runBlocking {
        val item = addMedia("photo.jpg", MediaKind.Photo)
        val bare = fr.bajou.core.JpegContainer.removeMetadata(bytes(item.uri()))
        resolver.openOutputStream(item.uri(), "rwt")!!.use { it.write(bare) }
        val path = column(item, MediaColumns.DATA)!!
        assertTrue("date of the file refused", File(path).setLastModified(1_600_000_000_000))
        scan(path)
        val now = item.copy(sizeBytes = bare.size.toLong())
        DeviceCompressionEngine(context).compress(now, CompressionSettings.Light, lighter)
        replacer.replace(now, lighter)
        Thread.sleep(2_000)
        assertEquals("1600000000", column(item, MediaColumns.DATE_MODIFIED))
    }
}
