package fr.magicwand.essai

import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Passe de vrais fichiers dans la vraie photothèque Android. */
@RunWith(AndroidJUnit4::class)
class CompressionTest {
    @get:Rule val permissions = grantMedia()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val library = Library(context)

    private fun verify(o: Outcome) {
        Log.i("Essai", report(listOf(o), Level.Optimal))
        assertTrue(o.outputSize < o.source.size)
        assertTrue("perdu : " + o.checks.filter { it.ok == false }.map { it.label }, o.checks.none { it.ok == false })
        assertEquals(true, o.checks.first { it.label == "Date" }.ok)
        assertEquals(true, o.checks.first { it.label == "Lieu" }.ok)
    }

    @Test fun photo() {
        val source = addMedia("photo.jpg", false)
        val original = library.open(source.uri).use { it.readBytes() }
        val o = PhotoCompressor(library).compress(source, Level.Optimal)
        verify(o)
        assertTrue(o.quality!! >= Level.Optimal.fidelity)
        assertEquals(3, o.notes.size)
        val copy = library.open(o.output!!).use { it.readBytes() }
        assertEquals(6, ExifInterface(copy.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        if (Build.VERSION.SDK_INT >= 34) {
            assertTrue("fichier de test sans HDR", BitmapFactory.decodeByteArray(original, 0, original.size).hasGainmap())
            assertTrue("HDR perdu", BitmapFactory.decodeByteArray(copy, 0, copy.size).hasGainmap())
        }
        assertArrayEquals("original modifié", original, library.open(source.uri).use { it.readBytes() })
    }

    @Test fun photoSansAnimation() {
        val source = addMedia("photo.jpg", false)
        val o = PhotoCompressor(library).compress(source, Level.Optimal, keepMotion = false)
        verify(o)
        val copy = library.open(o.output!!).use { it.readBytes() }
        assertEquals(0L, fr.magicwand.core.JpegContainer.extras(copy).motionVideoBytes)
        if (Build.VERSION.SDK_INT >= 34) assertTrue("HDR perdu", BitmapFactory.decodeByteArray(copy, 0, copy.size).hasGainmap())
    }

    @Test fun video() = runBlocking {
        val source = addMedia("video.mp4", true)
        val original = library.open(source.uri).use { it.readBytes() }
        val o = VideoCompressor(context, library).compress(source, Level.Optimal, Codec.Hevc) {}
        verify(o)
        assertNotNull("fidélité non mesurée", o.quality)
        assertArrayEquals("original modifié", original, library.open(source.uri).use { it.readBytes() })
    }

    /** Une hauteur de 362 n'est pas gérée par l'encodeur du simulateur. */
    @Test fun videoDontLaTailleChangerait() = runBlocking {
        val source = addMedia("video-taille-rare.mp4", true)
        val error = runCatching { VideoCompressor(context, library).compress(source, Level.Optimal, Codec.Hevc) {} }.exceptionOrNull()
        assertTrue("attendu : refus, obtenu : $error", error is SkipException && "définition" in error.message!!)
    }
}
