package fr.bajou.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.app.ui.memory.Meeting
import fr.bajou.core.backup.MemoryNotes
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeMemoryNoteStore
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.Verdict
import fr.bajou.data.MediaRequests
import java.time.YearMonth
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class MemoryFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val photos = List(3) { photo(it + 1L) }
    private val place = FakeBackupPlace()
    private val asked = ArrayList<Intent>()
    private var picks = true

    /** Android's screens to pick a file. */
    private val system = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                asked += contract.createIntent(compose.activity, input)
                dispatchResult(requestCode, if (picks) Activity.RESULT_OK else Activity.RESULT_CANCELED, if (picks) Intent().setData(Uri.parse("content://files/1")) else null)
            }
        }
    }
    private val noRequest = object : MediaRequests {
        override fun trash(items: List<MediaItem>) = error("Nothing to discard here")
        override fun edit(items: List<MediaItem>) = error("Nothing to change here")
    }

    private fun services(decisions: FakeDecisionStore, notes: FakeMemoryNoteStore = FakeMemoryNoteStore()) =
        testServices(FakeMediaLibrary(*photos.toTypedArray()), decisions, noRequest, notes = notes, backups = place)

    private fun open(services: Services) = compose.setContent {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides system) { AppTheme { Meeting(services) { Navigation(services, false) {} } } }
    }

    private fun waitFor(text: String) = compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) { waitFor(text); compose.onNodeWithText(text).performClick() }

    private fun sorted() = FakeDecisionStore().also { store -> runBlocking { for (photo in photos) store.decide(photo.key, Verdict.Keep, YearMonth.of(2026, 8)) } }

    @Test fun savesFromTheAboutScreen() {
        val notes = FakeMemoryNoteStore()
        open(services(sorted(), notes))
        waitFor("Tout est bon.")
        compose.onNodeWithContentDescription("Réglages").performClick()
        tap("Mémoire de Bajou")
        waitFor("Le fichier ne contient aucune photo.")
        place.full = true
        tap("Enregistrer ma mémoire")
        waitFor("Je n’ai pas pu écrire ce fichier. Essaie un autre endroit.")
        assertNull("not called saved", notes.notes.value.savedAt)
        place.full = false
        tap("Enregistrer ma mémoire")
        waitFor("Enregistrée aujourd’hui. Le fichier ne contient aucune photo.")
        assertNotNull(place.file)
        assertTrue(asked.last().getStringExtra(Intent.EXTRA_TITLE)!!.endsWith(".bajou"))
    }

    @Test fun aNewPhoneStartsFromTheFile() {
        runBlocking { services(sorted()).memory.run { place.write(Uri.EMPTY, gather()) } }
        val here = FakeDecisionStore()
        open(services(here))
        tap("Reprendre ma mémoire")
        waitFor("Je me souviens de tout")
        compose.onNodeWithText("1 mois déjà trié").assertExists()
        assertEquals(photos.map { it.key }.toSet(), here.history.value.verdicts.keys)
        tap("Terminer")
        waitFor("Tout est bon.")
    }

    @Test fun aWrongFileChangesNothingAndSaysSo() {
        place.file = "a photo".toByteArray()
        val here = FakeDecisionStore()
        open(services(here))
        tap("Reprendre ma mémoire")
        waitFor("Ce fichier n’est pas une mémoire de Bajou.")
        assertTrue(here.history.value.verdicts.isEmpty())
        picks = false
        tap("Reprendre ma mémoire")
        tap("Commencer")
        waitFor("3 éléments")
    }

    @Test fun theScreenLeftOpenComesBackAfterAFirstMeeting() {
        val services = services(FakeDecisionStore())
        val phone = StateRestorationTester(compose)
        phone.setContent { AppTheme { Meeting(services) { Navigation(services, false) {} } } }
        tap("Commencer")
        waitFor("3 éléments")
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Mémoire de Bajou")
        phone.emulateSavedInstanceStateRestore()
        waitFor("Mémoire de Bajou")
    }

    @Test fun someoneWhoAlreadyUsesBajouIsNotAsked() {
        val notes = FakeMemoryNoteStore()
        open(services(sorted(), notes))
        waitFor("Tout est bon.")
        assertEquals(MemoryNotes(met = true), notes.notes.value)
    }
}
