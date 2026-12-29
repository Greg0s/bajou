package fr.magicwand.essai

import android.content.ContentValues
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Passe de vrais fichiers dans la vraie photothèque Android. À installer avec `adb install -g`. */
@RunWith(AndroidJUnit4::class)
class CompressionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val library = Library(context)

    private fun add(asset: String, video: Boolean): Media {
        val bytes = instrumentation.context.assets.open(asset).use { it.readBytes() }
        val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val mime = if (video) "video/mp4" else "image/jpeg"
        val name = "test-${System.nanoTime()}-$asset"
        val uri = context.contentResolver.insert(base, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
        })!!
        context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        return Media(uri, name, bytes.size.toLong(), mime, video, 0)
    }

    private fun verify(o: Outcome) {
        Log.i("Essai", report(listOf(o), Level.Optimal))
        assertTrue(o.outputSize < o.source.size)
        assertTrue("perdu : " + o.checks.filter { it.ok == false }.map { it.label }, o.checks.none { it.ok == false })
        assertEquals(true, o.checks.first { it.label == "Date" }.ok)
        assertEquals(true, o.checks.first { it.label == "Lieu" }.ok)
    }

    @Test fun photo() {
        val source = add("photo.jpg", false)
        val original = library.open(source.uri).use { it.readBytes() }
        val o = PhotoCompressor(library).compress(source, Level.Optimal)
        verify(o)
        assertTrue(o.quality!! >= 0.98)
        assertEquals(2, o.notes.size)
        val copy = library.open(o.output!!).use { it.readBytes() }
        assertEquals(6, ExifInterface(copy.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        if (Build.VERSION.SDK_INT >= 34) {
            assertTrue("fichier de test sans HDR", BitmapFactory.decodeByteArray(original, 0, original.size).hasGainmap())
            assertTrue("HDR perdu", BitmapFactory.decodeByteArray(copy, 0, copy.size).hasGainmap())
        }
        assertArrayEquals("original modifié", original, library.open(source.uri).use { it.readBytes() })
    }

    @Test fun video() = runBlocking {
        val source = add("video.mp4", true)
        val original = library.open(source.uri).use { it.readBytes() }
        val o = VideoCompressor(context, library).compress(source, Level.Optimal, Codec.Hevc) {}
        verify(o)
        assertArrayEquals("original modifié", original, library.open(source.uri).use { it.readBytes() })
    }
}
