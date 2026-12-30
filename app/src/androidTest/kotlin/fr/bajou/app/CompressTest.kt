package fr.bajou.app

import android.Manifest
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Compresses a photo that belongs to another app, the way a person does, with the real system question and service. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CompressTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule(order = 0) val captures = Captures()
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val original = instrumentation.context.assets.open("photo.jpg").use { it.readBytes() }

    /** Other tests count the photos left to sort. */
    @After fun removePhoto() {
        shell("rm -f $PHOTO")
        assertNull("photo still indexed", scan(PHOTO))
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private fun scan(path: String): Uri? {
        var found: Uri? = null
        val scanned = CountDownLatch(1)
        MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, uri -> found = uri; scanned.countDown() }
        assertTrue("$path not scanned", scanned.await(20, TimeUnit.SECONDS))
        return found
    }

    /** Copied by the shell, so that the photo does not belong to the app, like the ones taken by the camera. */
    private fun addPhoto(): Uri {
        val source = File(context.getExternalFilesDir(null), "compress-test.jpg").apply { writeBytes(original) }
        shell("mkdir -p /sdcard/DCIM/Camera")
        shell("cp $source $PHOTO")
        return checkNotNull(scan(PHOTO)) { "photo not indexed" }
    }

    private fun read(uri: Uri) = context.contentResolver.openInputStream(MediaStore.setRequireOriginal(uri))!!.use { it.readBytes() }
    private fun waitFor(text: String) = screen.waitUntilAtLeastOneExists(hasText(text, substring = true), 30_000)
    private fun answerSystem(button: String) = checkNotNull(device.wait(Until.findObject(By.res("android:id/$button")), 20_000)) { "No system question" }.click()

    @Test fun aCameraPhotoIsReplacedOnlyOnceAllowed() {
        val uri = addPhoto()
        val trashedBefore = trashed()
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("à gagner")
            screen.onNodeWithText("Alléger").performScrollTo().performClick()
            waitFor("Alléger, gagner"); captures.take("compress-1-choice")
            screen.onNodeWithText("Voir l’effet").performScrollTo().performClick()
            waitFor("tu ne devrais voir"); captures.take("compress-2-effect")
            screen.onNodeWithText("Garder ce réglage").performClick()

            waitFor("Alléger, gagner")
            screen.onNodeWithText("Alléger, gagner", substring = true).performClick()
            answerSystem("button2")
            waitFor("Alléger, gagner")
            assertArrayEquals("refused by the person", original, read(uri))

            screen.onNodeWithText("Alléger, gagner", substring = true).performClick()
            answerSystem("button1")
            waitFor("Terminer"); waitFor("Libérer"); captures.take("compress-3-result")
            val lighter = read(uri)
            assertTrue("${lighter.size} of ${original.size}", lighter.size < original.size * 0.9)
            assertEquals("the original is in the trash", trashedBefore + 1, trashed())
            screen.onNodeWithText("Terminer").performClick()
            waitFor("Tout est léger")
        }
    }

    private fun trashed(): Int {
        val query = android.os.Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE '%compress-test%'")
        }
        return context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null, query, null)!!.use { it.count }
    }

    private companion object {
        const val PHOTO = "/sdcard/DCIM/Camera/compress-test.jpg"
    }
}
