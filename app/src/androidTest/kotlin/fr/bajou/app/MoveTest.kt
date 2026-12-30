package fr.bajou.app

import android.Manifest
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
import fr.bajou.core.media.MediaItem
import fr.bajou.data.uri
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Moves files between folders on a real Android, out of the folder of another app too. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MoveTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule(order = 0) val captures = Captures()
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val bytes = instrumentation.context.assets.open("photo.jpg").use { it.readBytes() }
    private val services = (context.applicationContext as MainApplication).services
    private val chat = "Android/media/com.whatsapp/WhatsApp/Media/Photos/"
    private val family = "Pictures/Famille/"

    private fun photos() = runBlocking {
        services.library.refresh()
        services.library.items.first { items -> items.count { it.name.startsWith("move-test") } == 3 }.filter { it.name.startsWith("move-test") }
    }
    private fun content(item: MediaItem) = context.contentResolver.openInputStream(MediaStore.setRequireOriginal(item.uri()))!!.use { it.readBytes() }

    private fun waitFor(text: String) = screen.waitUntilAtLeastOneExists(hasText(text), 20_000)
    private fun tap(text: String) { waitFor(text); screen.onNodeWithText(text).performClick() }
    private fun scrollAndTap(text: String) { waitFor(text); screen.onNodeWithText(text).performScrollTo().performClick() }
    private fun answerSystem(button: String) = checkNotNull(device.wait(Until.findObject(By.res("android:id/$button")), 20_000)) { "No system question" }.click()

    /** The other tests count the files of the phone. */
    @After fun cleanUp() = SharedStorage.deletePhotos("move-test")

    @Test fun filesArriveWholeAndReplaceNothing() {
        val other = bytes + 0 // Another content under a name that is already taken.
        SharedStorage.addPhoto(chat, "move-test-1.jpg", bytes)
        SharedStorage.addPhoto(chat, "move-test-2.jpg", bytes)
        SharedStorage.addPhoto(family, "move-test-1.jpg", other)
        runBlocking { services.filing.create("Famille") }
        val before = photos()
        val (there, leaving) = before.partition { it.folder == family }

        ActivityScenario.launch(MainActivity::class.java).use {
            scrollAndTap("Mes dossiers")
            waitFor("À remettre en ordre"); captures.take("app-6-folders")
            scrollAndTap("Photos")
            tap("Tout choisir"); captures.take("app-7-folder")
            tap("Ranger 2 éléments ailleurs")
            tap("Famille")
            answerSystem("button2")
            waitFor("Ranger 2 éléments ailleurs")
            assertEquals("refused by the person", before.toSet(), photos().toSet())

            tap("Ranger 2 éléments ailleurs")
            tap("Famille")
            answerSystem("button1")
            waitFor("2 éléments sont rangés."); captures.take("app-8-moved")
        }

        val after = photos().associateBy { it.id }
        assertEquals(there.single(), after[there.single().id])
        assertArrayEquals("the file already there is untouched", other, content(there.single()))
        for (item in leaving) {
            val moved = after.getValue(item.id)
            val name = if (item.name == "move-test-1.jpg") "move-test-1 (1).jpg" else item.name
            assertEquals("same id, dates and size", item.copy(folder = family, name = name), moved)
            assertArrayEquals("same content", bytes, content(moved))
        }
    }
}
