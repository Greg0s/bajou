package fr.bajou.app

import android.Manifest
import android.media.MediaScannerConnection
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import fr.bajou.core.testing.Pictures
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Near-identical photos on a real Android: real thumbnails, real decoder, and the face model read from the installed app. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ChooseTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule(order = 0) val captures = Captures()
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder = "/sdcard/DCIM/Choose"

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    /** Tells Android about new files, and waits until it knows. */
    private fun scan(names: List<String>) {
        val scanned = CountDownLatch(names.size)
        MediaScannerConnection.scanFile(context, names.map { "$folder/$it.jpg" }.toTypedArray(), null) { _, _ -> scanned.countDown() }
        assertTrue("not indexed", scanned.await(20, TimeUnit.SECONDS))
    }

    private fun addPhotos(names: List<String>) {
        shell("mkdir -p $folder")
        for (name in names) {
            val source = File(context.getExternalFilesDir(null), "$name.jpg").apply { writeBytes(Pictures.bytes(name)) }
            shell("cp $source $folder/$name.jpg")
        }
        scan(names)
    }

    /** The other tests count the photos of the phone. */
    @After fun removePhotos() {
        for (id in indexed()) shell("content delete --uri content://media/external/images/media/$id")
        shell("rm -r $folder")
        assertEquals("photos left behind", emptyList<Long>(), indexed())
    }

    private fun indexed(): List<Long> {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val here = "${MediaStore.MediaColumns.RELATIVE_PATH} = 'DCIM/Choose/'"
        return context.contentResolver.query(images, arrayOf(MediaStore.MediaColumns._ID), here, null, null)!!.use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }
    }

    private fun waitFor(text: String) = screen.waitUntilAtLeastOneExists(hasText(text, substring = true), 30_000)
    private fun tap(text: String) { waitFor(text); screen.onNodeWithText(text, substring = true).performClick() }

    @Test fun choosesAmongFacesAndGroups() {
        addPhotos(Pictures.solo)
        addPhotos(Pictures.family)
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Choisir")
            // Both series were added within the same second: either can come first.
            repeat(2) {
                screen.waitUntilAtLeastOneExists(hasContentDescription("Photo 1"), 30_000)
                val alone = screen.onAllNodes(hasText("Le même visage sur 5 photos", substring = true)).fetchSemanticsNodes().isNotEmpty()
                if (!alone) waitFor("Une ligne par personne")
                screen.onNodeWithContentDescription("Photo 1").performClick()
                waitFor("Garder 1")
                Thread.sleep(2_000) // Lets the close-ups appear, for the picture only.
                captures.take(if (alone) "choose-1-one-face" else "choose-2-family")
                tap(if (alone) "Garder 1, jeter 4" else "Garder 1, jeter 3")
            }
        }
    }
}
