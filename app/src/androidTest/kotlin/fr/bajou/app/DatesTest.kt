package fr.bajou.app

import android.Manifest
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import fr.bajou.core.JpegContainer
import fr.bajou.core.details.ArraySource
import fr.bajou.core.details.Change
import fr.bajou.core.details.DetailsChange
import fr.bajou.core.details.DetailsFile
import fr.bajou.core.details.EditedSource
import fr.bajou.core.details.readAll
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.MediaKind
import java.io.File
import java.time.OffsetDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Gives a place to files of the camera on a real Android: real permissions, real storage, real readers. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DatesTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule(order = 0) val captures = Captures()
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val biarritz = GeoPoint(43.48055, -1.55684)
    private val folder = "/sdcard/DCIM/Camera"

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private fun scan(name: String) {
        val scanned = CountDownLatch(1)
        MediaScannerConnection.scanFile(context, arrayOf("$folder/$name"), null) { _, _ -> scanned.countDown() }
        assertTrue("$name not scanned", scanned.await(20, TimeUnit.SECONDS))
    }

    /** Copied by the shell, so that the file does not belong to the app, like the ones taken by the camera. */
    private fun add(asset: String, name: String): ByteArray {
        val taken = ArraySource(instrumentation.context.assets.open(asset).use { it.readBytes() })
        val kind = if (name == VIDEO) MediaKind.Video else MediaKind.Photo
        val bytes = EditedSource(taken, DetailsFile.edit(taken, kind, DetailsChange(place = Change.Remove))).readAll()
        val source = File(context.getExternalFilesDir(null), name).apply { writeBytes(bytes) }
        shell("mkdir -p $folder")
        shell("cp $source $folder/$name")
        scan(name)
        return bytes
    }

    @After fun clean() {
        for (name in listOf(PHOTO, VIDEO)) { shell("rm -f $folder/$name"); scan(name) }
    }

    /** Address and date of a file, as every gallery sees them. */
    private fun indexed(name: String): Pair<Uri, Long> {
        val images = if (name == VIDEO) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_TAKEN)
        return context.contentResolver.query(images, columns, "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf(name), null)!!.use {
            assertTrue("$name is not in the library", it.moveToFirst())
            Uri.withAppendedPath(images, it.getString(0)) to it.getLong(1)
        }
    }

    private fun content(uri: Uri) = context.contentResolver.openInputStream(MediaStore.setRequireOriginal(uri))!!.use { it.readBytes() }
    private fun exists(text: String) = screen.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = captures.ifItFails("dates") { screen.waitUntilAtLeastOneExists(hasText(text, substring = true), 20_000) }
    private fun tap(text: String) { waitFor(text); screen.onAllNodes(hasText(text, substring = true)).onFirst().performClick() }

    @Test fun givesAPlaceToCameraFiles() {
        val photo = add("photo.jpg", PHOTO)
        val video = add("video.mp4", VIDEO)
        val before = listOf(PHOTO, VIDEO).associateWith(::indexed)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Dates et lieux")
            screen.onAllNodes(hasText("Dates et lieux")).onFirst().performScrollTo()
            tap("Dates et lieux")
            // The files were not taken at the same time: each group gets its place in turn.
            var round = 0
            while (true) {
                captures.ifItFails("dates") { screen.waitUntil(20_000) { exists("Choisir le lieu") || exists("Appliquer") || exists("ont un lieu") } }
                if (exists("ont un lieu")) break
                assertTrue("too many groups", ++round <= 4)
                if (exists("Choisir le lieu")) {
                    tap("Choisir le lieu")
                    waitFor("Choisir ce lieu")
                    screen.onNode(hasSetTextAction()).performTextInput("biarritz")
                    tap("Pyrénées-Atlantiques, France")
                    screen.waitForIdle()
                    if (round == 1) captures.take("dates-1-picker")
                    tap("Choisir ce lieu")
                }
                tap("Appliquer")
                checkNotNull(device.wait(Until.findObject(By.res("android:id/button1")), 20_000)) { "No system question" }.click()
                waitFor("élément modifié")
                if (round == 1) captures.take("dates-2-done")
                tap("Continuer")
            }
        }
        for ((name, old) in before) {
            val now = indexed(name)
            assertEquals("$name keeps its address and its date", old, now)
        }
        val newPhoto = content(before.getValue(PHOTO).first)
        val place = DetailsFile.read(ArraySource(newPhoto), MediaKind.Photo).place!!
        assertTrue("$place", place.distanceKm(biarritz) < 0.5)
        fun pixels(b: ByteArray) = JpegContainer.parse(b).let { b.copyOfRange(it.scanStart, b.size) }
        assertArrayEquals("the picture is untouched", pixels(photo), pixels(newPhoto))

        // Android could hide the place, now that there is one, from whoever opens the file to write.
        val services = (context.applicationContext as MainApplication).services
        val item = runBlocking { services.library.items.first().single { it.name == PHOTO } }
        val later = OffsetDateTime.parse("2025-06-01T12:00:00+02:00")
        assertNull(runBlocking { services.details.editor.edit(item, DetailsChange(date = Change.To(later))) })
        val redated = DetailsFile.read(ArraySource(content(before.getValue(PHOTO).first)), MediaKind.Photo)
        assertEquals(later.toInstant() to place, redated.date!!.exact to redated.place)

        val uri = MediaStore.setRequireOriginal(before.getValue(VIDEO).first)
        val location = MediaMetadataRetriever().use { reader ->
            context.contentResolver.openFileDescriptor(uri, "r")!!.use { reader.setDataSource(it.fileDescriptor) }
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
        }
        assertTrue("Android reads the place of the video: $location", location!!.startsWith("+43.48"))
        assertTrue(content(before.getValue(VIDEO).first).size > video.size)
    }

    private companion object {
        const val PHOTO = "dates-test.jpg"
        const val VIDEO = "dates-test.mp4"
    }
}
