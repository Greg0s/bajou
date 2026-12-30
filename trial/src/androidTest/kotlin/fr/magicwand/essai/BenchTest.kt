package fr.magicwand.essai

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.bajou.core.media.MediaKind
import fr.bajou.data.testing.addMedia
import fr.bajou.data.testing.grantMedia
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BenchTest {
    @get:Rule val permissions = grantMedia()

    @Test fun measuresOnlyTheTestFolder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val outside = addMedia("photo.jpg", MediaKind.Photo)
        val photo = addMedia("photo.jpg", MediaKind.Photo, "Pictures/${BenchActivity.FOLDER}/")
        val video = addMedia("video.mp4", MediaKind.Video, "Movies/${BenchActivity.FOLDER}/")
        val folder = File(context.getExternalFilesDir(null), "bench").apply { deleteRecursively() }
        val report = File(folder, "report.txt")
        ActivityScenario.launch(BenchActivity::class.java).use {
            val end = System.currentTimeMillis() + 90_000
            while (System.currentTimeMillis() < end && !(report.exists() && report.readText().endsWith("DONE\n"))) Thread.sleep(500)
        }
        val text = report.readText()
        assertTrue(text, text.endsWith("DONE\n"))
        assertFalse(text, outside.name in text)
        assertTrue(text, File(folder, "${photo.name}.Optimal.jpg").length() in 1 until photo.sizeBytes)
        assertTrue(text, File(folder, "${video.name}.Optimal.Hevc.mp4").length() in 1 until video.sizeBytes)
    }
}
