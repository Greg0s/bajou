package fr.bajou.app

import android.Manifest
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import fr.bajou.core.triage.SortMode
import java.util.regex.Pattern
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A real video, played by the real Android inside the app.
 * There is no Compose rule here on purpose: it waits for a still screen, so for the end of the video.
 */
@RunWith(AndroidJUnit4::class)
class VideoTest {
    @get:Rule val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule val captures = Captures()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as MainApplication
    private val device = UiDevice.getInstance(instrumentation)
    private val patience = Configurator.getInstance().waitForIdleTimeout

    @Before fun addVideo() {
        Configurator.getInstance().waitForIdleTimeout = 0
        runBlocking { app.services.sortModes.save(SortMode.Grid) }
        SharedStorage.addPhoto("DCIM/Camera/", NAME, instrumentation.context.assets.open("clip.mp4").use { it.readBytes() })
    }

    @After fun removeVideo() {
        Configurator.getInstance().waitForIdleTimeout = patience
        val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val ids = app.contentResolver.query(videos, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf(NAME), null)!!
            .use { c -> List(c.count) { c.moveToPosition(it); c.getLong(0) } }
        SharedStorage.deletePhotos(ids.map { android.content.ContentUris.withAppendedId(videos, it) })
    }

    private fun find(what: BySelector) = checkNotNull(device.wait(Until.findObject(what), 20_000)) { "Not on screen: $what" }

    @Test fun aVideoPlaysInPlace() {
        ActivityScenario.launch(MainActivity::class.java).use {
            captures.ifItFails("video") {
                find(By.textStartsWith("Trier les photos")).click()
                find(By.text("Tout garder"))
                Thread.sleep(1_000) // The page has slid into place.
                find(By.descStartsWith("Vidéo du")).longClick()
                find(By.desc("Lire la vidéo")).click()
                // The time only moves if the phone decodes the file.
                find(By.text(Pattern.compile("0:0[2-6]")))
                captures.take("video-playing")
                find(By.desc("Mettre en pause")).click()
                find(By.desc("Lire la vidéo"))
            }
        }
    }

    private companion object { const val NAME = "video-test.mp4" }
}
