package fr.bajou.app

import android.Manifest
import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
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
import androidx.test.uiautomator.UiDevice
import fr.bajou.core.media.MediaItem
import fr.bajou.data.MediaMover
import fr.bajou.data.uri
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    private val chat = "Android/media/fr.bajou.movetest/Photos/"
    private val family = "Pictures/Bajou-test/"

    /** A photo without any date inside, as messaging apps save them: only the date of the file is left. */
    private fun undated() = ByteArrayOutputStream().also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size).compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()

    /** The library once it matches [ready]. A wait without an end would hide the reason of a failure. */
    private fun library(ready: (List<MediaItem>) -> Boolean): List<MediaItem> = runBlocking {
        services.library.refresh()
        var seen = emptyList<MediaItem>()
        withTimeoutOrNull(20_000) { services.library.items.first { items -> seen = items; ready(items) } } ?: error("The library shows $seen")
    }

    private fun photos() = library { items -> items.count { it.name.startsWith("move-test") } == 3 }.filter { it.name.startsWith("move-test") }
    private fun content(item: MediaItem) = context.contentResolver.openInputStream(MediaStore.setRequireOriginal(item.uri()))!!.use { it.readBytes() }

    private fun waitFor(text: String) = captures.ifItFails("move") { screen.waitUntilAtLeastOneExists(hasText(text), 20_000) }
    private fun tap(text: String) { waitFor(text); screen.onNodeWithText(text).performClick() }
    private fun scrollAndTap(text: String) { waitFor(text); screen.onNodeWithText(text).performScrollTo().performClick() }

    /** The other tests count the files of the phone. */
    @After fun cleanUp() = SharedStorage.deleteFolders("Android/media/fr.bajou.movetest/", "Pictures/Bajou-test/", "DCIM/Bajou-test/")

    @Test fun filesArriveWholeAndReplaceNothing() {
        val undated = undated()
        val other = bytes + 0 // Another content under a name that is already taken.
        SharedStorage.addPhoto(chat, "move-test-1.jpg", undated)
        SharedStorage.addPhoto(chat, "move-test-2.jpg", bytes)
        SharedStorage.addPhoto(family, "move-test-1.jpg", other)
        runBlocking { services.filing.create("Bajou-test") }
        val before = photos()
        val (there, leaving) = before.partition { it.folder == family }

        ActivityScenario.launch(MainActivity::class.java).use {
            scrollAndTap("Mes dossiers")
            waitFor("À remettre en ordre"); captures.take("app-6-folders")
            scrollAndTap("Photos")
            tap("Tout choisir"); captures.take("app-7-folder")
            tap("Ranger 2 éléments ailleurs")
            tap("Bajou-test")
            device.answerSystem("button2")
            waitFor("Ranger 2 éléments ailleurs")
            assertEquals("refused by the person", before.toSet(), photos().toSet())

            tap("Ranger 2 éléments ailleurs")
            tap("Bajou-test")
            device.answerSystem("button1")
            waitFor("2 éléments sont rangés."); captures.take("app-8-moved")
        }

        val after = photos()
        assertEquals("nothing left behind", setOf(family), after.map { it.folder }.toSet())
        assertTrue("the file already there keeps its place", there.single() in after)
        assertArrayEquals("the file already there is untouched", other, content(there.single()))
        for (item in leaving) {
            val name = if (item.name == "move-test-1.jpg") "move-test-1 (1).jpg" else item.name
            val moved = after.single { it.name == name }
            assertEquals("same dates and size", item.copy(id = moved.id, addedAt = moved.addedAt, folder = family, name = name), moved)
            assertArrayEquals("same content", if (item.name == "move-test-1.jpg") undated else bytes, content(moved))
        }
    }

    @Test fun aDeletedFolderGoesToTheTrash() {
        SharedStorage.addPhoto(family, "move-test-4.jpg", bytes)
        SharedStorage.addPhoto(family, "move-test-5.jpg", bytes + 0)
        runBlocking { services.filing.create("Bajou-test") }
        library { items -> items.count { it.folder == family } == 2 }
        ActivityScenario.launch(MainActivity::class.java).use {
            scrollAndTap("Mes dossiers")
            scrollAndTap("Bajou-test")
            tap("Supprimer ce dossier")
            tap("Mettre 2 éléments à la corbeille")
            device.answerSystem("button2")
            waitFor("Supprimer ce dossier")
            assertEquals("refused by the person", 2, library { true }.count { it.folder == family })

            tap("Supprimer ce dossier"); waitFor("Annuler"); captures.take("app-9-folder-deleting")
            tap("Mettre 2 éléments à la corbeille")
            device.answerSystem("button1")
            waitFor("Le dossier Bajou-test est supprimé"); captures.take("app-10-folder-deleted")
        }
        assertEquals("both can be restored", 2, trashed())
        assertTrue("the folder left the list", runBlocking { services.filing.folders.first().mine.none { it.path == family } })
    }

    private fun trashed(): Int {
        val query = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.RELATIVE_PATH} = '$family'")
        }
        return context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID), query, null)!!.use { it.count }
    }

    @Test fun aRenamedFileKeepsItsIdAndDates() {
        // Created by the app: Android does not ask anything, and the move itself is the same.
        val uri = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "move-test-3.jpg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Bajou-test/")
            },
        )!!
        context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        val item = library { items -> items.any { it.uri() == uri && it.sizeBytes == bytes.size.toLong() } }.first { it.uri() == uri }
        val moved = runBlocking { MediaMover(context).move(item, family) }
        assertEquals(item.copy(folder = family), moved)
        assertArrayEquals(bytes, content(moved!!))
    }
}
