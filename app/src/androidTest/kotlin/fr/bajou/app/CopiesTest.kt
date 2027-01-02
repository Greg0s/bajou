package fr.bajou.app

import android.Manifest
import android.provider.MediaStore
import android.util.Log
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
import fr.bajou.core.media.MediaItem
import fr.bajou.data.DeviceCopyReader
import fr.bajou.data.RoomCopyStore
import fr.bajou.data.uri
import kotlin.random.Random
import kotlin.time.measureTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The same photo in two folders of a real Android, up to the system trash. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CopiesTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule(order = 0) val captures = Captures()
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val photo = instrumentation.context.assets.open("photo.jpg").use { it.readBytes() }
    private val services = (context.applicationContext as MainApplication).services

    private fun photos(count: Int): List<MediaItem> = runBlocking {
        services.library.refresh()
        var seen = emptyList<MediaItem>()
        withTimeoutOrNull(20_000) { services.library.items.first { items -> seen = items.filter { it.name.startsWith("copies-test") }; seen.size == count } }
        assertEquals("$seen", count, seen.size)
        seen
    }

    private fun waitFor(text: String) = captures.ifItFails("copies") { screen.waitUntilAtLeastOneExists(hasText(text, substring = true), 30_000) }
    private fun tap(text: String) { waitFor(text); screen.onNodeWithText(text, substring = true).performClick() }

    @Before fun nothingElseOnThePhone() = SharedStorage.assertNoPhoto()
    @After fun cleanUp() = SharedStorage.deleteFolders(*FOLDERS)

    @Test fun oneOfTwoCopiesLeaves() {
        for (folder in FOLDERS) SharedStorage.addPhoto(folder, "copies-test.jpg", photo)
        photos(2)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("1 copie")
            screen.onNodeWithText("Doublons").performScrollTo().performClick()
            waitFor("Copies identiques")
            Thread.sleep(2_000) // Lets the picture appear, for the capture only.
            captures.take("copies-1-found")
            tap("Jeter 1 copie")
            tap("Mettre 1 élément à la corbeille")
            assertEquals("nothing leaves before Android's question", 2, photos(2).size)
            checkNotNull(UiDevice.getInstance(instrumentation).wait(Until.findObject(By.res("android:id/button1")), 20_000)) { "No system question" }.click()
            waitFor("1 élément est dans la corbeille")
        }
        val left = photos(1).single()
        val bytes = context.contentResolver.openInputStream(MediaStore.setRequireOriginal(left.uri()))!!.use { it.readBytes() }
        assertArrayEquals("the copy that stays is untouched", photo, bytes)
    }

    /** The job log prints the times under "Bajou". A phone is not an emulator: they only show an order of magnitude. */
    @Test fun readingTakesLittleTime() {
        val bytes = photo + Random(1).nextBytes(4_000_000)
        val almost = bytes.copyOf().also { it[it.size / 3]++ } // Between two of the parts read first.
        for (i in 1..COUNT) SharedStorage.addPhoto(FOLDERS[0], "copies-test-$i.jpg", if (i == COUNT) almost else bytes)
        val items = photos(COUNT).sortedBy { it.name.filter(Char::isDigit).toInt() }
        val reader = DeviceCopyReader(context, RoomCopyStore(context, name = null))
        runBlocking {
            val first = measureTime { assertEquals("alike at first sight", 1, reader.fingerprints(items).values.toSet().size) }
            val again = measureTime { assertEquals(COUNT, reader.fingerprints(items).size) }
            val every = measureTime { assertEquals("told apart", 2, reader.wholePrints(items).values.toSet().size) }
            val everyAgain = measureTime { assertEquals(COUNT, reader.wholePrints(items).size) }
            val whole = measureTime { assertTrue(reader.identical(items[0], items[1])) }
            assertFalse("one byte differs", reader.identical(items.first(), items.last()))
            Log.i("Bajou", "copies: $COUNT files of 4 MB read in $first, again in $again, every byte in $every, again in $everyAgain, two compared whole in $whole")
        }
    }

    private companion object {
        val FOLDERS = arrayOf("DCIM/Copies/", "Pictures/Copies/")
        const val COUNT = 20
    }
}
