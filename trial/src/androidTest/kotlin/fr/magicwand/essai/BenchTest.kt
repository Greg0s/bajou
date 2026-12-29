package fr.magicwand.essai

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BenchTest {
    @get:Rule val permissions = grantMedia()

    @Test fun measuresOnlyTheTestFolderAndLeavesNoCopyInTheGallery() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val outside = addMedia("photo.jpg", false)
        val photo = addMedia("photo.jpg", false, "Pictures/${BenchActivity.FOLDER}")
        val video = addMedia("video.mp4", true, "Movies/${BenchActivity.FOLDER}")
        val folder = File(context.getExternalFilesDir(null), "bench").apply { deleteRecursively() }
        val report = File(folder, "report.txt")
        ActivityScenario.launch(BenchActivity::class.java).use {
            val end = System.currentTimeMillis() + 90_000
            while (System.currentTimeMillis() < end && !(report.exists() && report.readText().endsWith("DONE\n"))) Thread.sleep(500)
        }
        val text = report.readText()
        assertTrue(text, text.endsWith("DONE\n"))
        assertFalse(text, outside.name in text)
        assertTrue(File(folder, "${photo.name}.Optimal.jpg").length() in 1 until photo.size)
        assertTrue(File(folder, "${video.name}.Optimal.Hevc.mp4").length() in 1 until video.size)
        val stem = photo.name.substringBefore('.')
        context.contentResolver.query(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null,
            "_display_name LIKE ? AND relative_path LIKE ?", arrayOf("$stem%", "%${Library.FOLDER}%"), null,
        )!!.use { assertEquals(0, it.count) }
    }
}
