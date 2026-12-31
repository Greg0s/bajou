package fr.bajou.app

import android.Manifest
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import fr.bajou.core.triage.SortMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A real video, played by the real Android inside the app. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class VideoTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule(order = 0) val captures = Captures()
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as MainApplication

    @Before fun addVideo() {
        runBlocking { app.services.sortModes.save(SortMode.Grid) }
        SharedStorage.addPhoto("DCIM/Camera/", NAME, instrumentation.context.assets.open("clip.mp4").use { it.readBytes() })
    }

    @After fun removeVideo() {
        val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val ids = app.contentResolver.query(videos, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf(NAME), null)!!
            .use { c -> List(c.count) { c.moveToPosition(it); c.getLong(0) } }
        SharedStorage.deletePhotos(ids.map { android.content.ContentUris.withAppendedId(videos, it) })
    }

    @Test fun aVideoPlaysInPlace() {
        ActivityScenario.launch(MainActivity::class.java).use {
            captures.ifItFails("video") {
                screen.waitUntilAtLeastOneExists(hasText("Trier les photos", substring = true), 20_000)
                screen.onNodeWithText("Trier les photos", substring = true).performScrollTo().performClick()
                screen.waitUntilAtLeastOneExists(hasText("Tout garder"), 20_000)
                screen.onNodeWithContentDescription("Vidéo du", substring = true).performTouchInput { longClick() }
                screen.waitUntilAtLeastOneExists(hasContentDescription("Lire la vidéo"), 20_000)
                screen.onNodeWithContentDescription("Lire la vidéo").performClick()
                // The time only moves if the phone decodes the file.
                screen.waitUntilAtLeastOneExists(hasText("0:02"), 20_000)
                captures.take("video-playing")
                screen.onNodeWithContentDescription("Mettre en pause").performClick()
                screen.waitUntilAtLeastOneExists(hasContentDescription("Lire la vidéo"), 20_000)
            }
        }
    }

    private companion object { const val NAME = "video-test.mp4" }
}
