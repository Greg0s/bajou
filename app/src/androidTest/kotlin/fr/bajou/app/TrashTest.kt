package fr.bajou.app

import android.Manifest
import android.content.ContentResolver
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The whole path on a real Android: real MediaStore, real database, real system trash. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TrashTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule(order = 0) val captures = Captures()
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val bytes = instrumentation.context.assets.open("photo.jpg").use { it.readBytes() }

    /** Copied by the shell, so that the photo does not belong to the app, like the ones taken by the camera. */
    private fun addPhoto(name: String) {
        val source = File(context.getExternalFilesDir(null), name).apply { writeBytes(bytes) }
        val target = "/sdcard/DCIM/Camera/$name"
        for (command in listOf("mkdir -p /sdcard/DCIM/Camera", "cp $source $target")) {
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        }
        val scanned = CountDownLatch(1)
        MediaScannerConnection.scanFile(context, arrayOf(target), null) { _, uri -> if (uri != null) scanned.countDown() }
        assertTrue("$name not indexed", scanned.await(20, TimeUnit.SECONDS))
    }

    /** Photos of this test, with whether they are in the trash. */
    private fun photos(): Map<Uri, Boolean> {
        val query = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE '%trash-test%'")
        }
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.IS_TRASHED)
        return context.contentResolver.query(images, columns, query, null)!!.use { c ->
            buildMap { while (c.moveToNext()) put(Uri.withAppendedPath(images, c.getString(0)), c.getInt(1) == 1) }
        }
    }

    /** Every photo Android knows about, whoever put it there. */
    private fun allPhotos(): List<String> {
        val columns = arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME)
        return context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns, null, null, null)!!.use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) + c.getString(1)) }
        }
    }

    private fun waitFor(text: String) = screen.waitUntilAtLeastOneExists(hasText(text, substring = true), 20_000)
    private fun tap(text: String) { waitFor(text); screen.onNodeWithText(text, substring = true).performClick() }
    private fun answerSystem(button: String) = checkNotNull(device.wait(Until.findObject(By.res("android:id/$button")), 20_000)) { "No system question" }.click()

    @Test fun nothingLeavesWithoutTheSystemConfirmation() {
        assertEquals("photos left by another test", emptyList<String>(), allPhotos())
        addPhoto("trash-test-1.jpg")
        addPhoto("trash-test-2.jpg")
        ActivityScenario.launch(MainActivity::class.java).use {
            // Android announces both photos one after the other, and a lot is fixed when it opens.
            waitFor("2 à trier")
            tap("Trier les photos")
            waitFor("1 sur 2"); captures.take("app-1-sort")
            tap("Jeter")
            waitFor("2 sur 2"); tap("Garder")
            waitFor("est rangé")
            assertEquals("deciding does not touch files", listOf(false, false), photos().values.toList())

            tap("Vérifier avant de jeter")
            tap("Mettre 1 élément à la corbeille")
            answerSystem("button2")
            waitFor("Mettre 1 élément à la corbeille"); captures.take("app-2-review")
            assertEquals("refused by the person", listOf(false, false), photos().values.toList())

            tap("Mettre 1 élément à la corbeille")
            answerSystem("button1")
            waitFor("1 élément est dans la corbeille"); captures.take("app-3-trashed")
            assertEquals(listOf(false, true), photos().values.sorted())
            tap("Terminer")
            waitFor("Tout est trié"); captures.take("app-4-home")

            Thread.sleep(2_000) // Every reading is over: only an announcement from Android can bring the next photo.
            addPhoto("trash-test-3.jpg")
            waitFor("Trier les photos"); captures.take("app-5-new-photo")
        }
        val kept = photos().filterValues { !it }.keys.first()
        val now = context.contentResolver.openInputStream(MediaStore.setRequireOriginal(kept))!!.use { it.readBytes() }
        assertArrayEquals("the kept photo is untouched", bytes, now)
    }
}
