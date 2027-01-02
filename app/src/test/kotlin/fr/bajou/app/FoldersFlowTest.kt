package fr.bajou.app

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeFileMover
import fr.bajou.core.testing.FakeFolderStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeSortModeStore
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Verdict
import fr.bajou.data.MediaRequests
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Puts photos in folders like a person, on an in-memory library. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class FoldersFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val family = "Pictures/Famille/"
    private val whatsApp = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/"
    private val first = photo(2, "2026-08-20")
    private val second = photo(1, "2026-08-10")
    private val library = FakeMediaLibrary(first, second, photo(3, "2026-05-03", folder = whatsApp), photo(4, "2026-05-02", folder = whatsApp))
    private val decisions = FakeDecisionStore()
    private val folders = FakeFolderStore(family)
    private var accepts = true
    /** Files Android leaves in place even after a yes. */
    private var stuck = emptySet<MediaItem>()
    private var asked = emptyList<MediaItem>()
    private fun folderOf(id: Long) = library.items.value.first { it.id == id }.folder

    /** Answers in place of Android when the app asks to change files. */
    private val system = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                dispatchResult(requestCode, if (accepts) Activity.RESULT_OK else Activity.RESULT_CANCELED, null)
            }
        }
    }

    private fun start() = compose.setContent {
        val requests = object : MediaRequests {
            override fun trash(items: List<MediaItem>) = intent().also { asked = items; if (accepts) library.remove(*(items - stuck).toTypedArray()) }
            override fun edit(items: List<MediaItem>) = intent().also { asked = items }
            private fun intent() = PendingIntent.getActivity(compose.activity, 0, Intent(), PendingIntent.FLAG_IMMUTABLE).intentSender
        }
        val services = testServices(library, decisions, requests, folders = folders, mover = FakeFileMover(library), modes = FakeSortModeStore(SortMode.OneByOne))
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides system) { AppTheme { Navigation(services, false) {} } }
    }
    private fun waitFor(text: String) = compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) { waitFor(text); compose.onNodeWithText(text).performClick() }
    private fun scrollAndTap(text: String) { waitFor(text); compose.onNodeWithText(text).performScrollTo().performClick() }
    private fun file(folder: String) {
        val chip = "Ranger dans $folder"
        compose.waitUntil(PATIENCE) { compose.onAllNodes(hasContentDescription(chip)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(chip).performScrollTo().performClick()
    }

    @Test fun filedWhileSortingThenMovedTogether() {
        start()
        scrollAndTap("Trier les photos d’août 2026")
        waitFor("Encore 2 éléments")
        file("Famille"); waitFor("Encore 1 élément")
        assertEquals("nothing moves while sorting", first.folder, folderOf(first.id))
        file("Famille"); waitFor("Août 2026 est rangé")
        waitFor("Ranger dans mes dossiers"); tap("Ranger dans mes dossiers")
        accepts = false
        tap("Ranger 2 éléments")
        compose.waitForIdle()
        assertEquals("refused by the person", first.folder, folderOf(first.id))
        accepts = true
        tap("Ranger 2 éléments")
        waitFor("2 éléments sont rangés.")
        assertEquals(setOf(first, second), asked.toSet())
        assertEquals(listOf(family, family), listOf(folderOf(first.id), folderOf(second.id)))
    }

    @Test fun undoingForgetsTheFolder() {
        start()
        scrollAndTap("Trier les photos d’août 2026")
        waitFor("Encore 2 éléments")
        file("Famille"); waitFor("Encore 1 élément")
        tap("Annuler"); waitFor("Encore 2 éléments")
        tap("Garder"); waitFor("Encore 1 élément")
        tap("Garder"); waitFor("Août 2026 est rangé")
        assertEquals(emptyMap<Any, Any>(), folders.plans.value)
        compose.onNodeWithText("Ranger dans mes dossiers").assertDoesNotExist()
    }

    // On the other tests' larger screen, any text field in a dialog keeps Robolectric busy forever.
    @Config(qualifiers = "fr-w320dp-h470dp-mdpi")
    @Test fun aNewFolderCanBeNamedWhileSorting() {
        start()
        scrollAndTap("Trier les photos d’août 2026")
        waitFor("Encore 2 éléments")
        compose.onNodeWithText("Nouveau dossier").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Voyages")
        tap("Créer"); waitFor("Encore 1 élément")
        assertEquals(setOf(family, "Pictures/Voyages/"), folders.folders.value)
        assertEquals(mapOf(first.key to "Pictures/Voyages/"), folders.plans.value)
    }

    @Test fun aWholeFolderIsMovedAtOnce() {
        start()
        scrollAndTap("Mes dossiers")
        scrollAndTap("WhatsApp Images")
        tap("Tout choisir")
        tap("Ranger 2 éléments ailleurs")
        tap("Famille")
        waitFor("2 éléments sont rangés.")
        assertEquals(listOf(family, family), listOf(folderOf(3), folderOf(4)))
        assertEquals(setOf(Verdict.Keep), decisions.history.value.verdicts.values.toSet())
    }

    private fun fillFamily() = listOf(photo(5, folder = family), photo(6, folder = family)).onEach(library::add)
    private fun openFamily() {
        start()
        scrollAndTap("Mes dossiers")
        scrollAndTap("Famille")
        waitFor("Supprimer ce dossier")
    }

    @Test fun aWholeFolderGoesToTheTrash() {
        val files = fillFamily()
        openFamily()
        tap("Supprimer ce dossier")
        tap("Annuler")
        assertEquals("nothing is asked before the person confirms", emptyList<MediaItem>(), asked)
        accepts = false
        tap("Supprimer ce dossier")
        tap("Mettre 2 éléments à la corbeille")
        waitFor("Supprimer ce dossier")
        assertEquals("refused by the person", setOf(family), folders.folders.value)
        accepts = true
        tap("Supprimer ce dossier")
        tap("Mettre 2 éléments à la corbeille")
        waitFor("Le dossier Famille est supprimé")
        waitFor("2 éléments sont dans la corbeille. Tu peux les récupérer pendant 30 jours.")
        assertEquals(files.toSet(), asked.toSet())
        assertEquals(emptySet<String>(), folders.folders.value)
        assertEquals("the other folders are untouched", setOf(1L, 2L, 3L, 4L), library.items.value.map { it.id }.toSet())
    }

    @Test fun aFolderStaysWithTheFileThatCouldNotLeave() {
        stuck = setOf(fillFamily()[0])
        openFamily()
        tap("Supprimer ce dossier")
        tap("Mettre 2 éléments à la corbeille")
        waitFor("1 élément n’a pas pu partir à la corbeille. Il est resté à sa place.")
        assertEquals(setOf(family), folders.folders.value)
    }

    @Test fun onlyTheChosenFilesGoToTheTrash() {
        val files = fillFamily()
        openFamily()
        compose.onAllNodes(isToggleable())[0].performClick()
        tap("Mettre 1 élément à la corbeille")
        waitFor("1 élément est dans la corbeille. Tu peux le récupérer pendant 30 jours.")
        assertEquals(1, asked.size)
        assertEquals(files - asked.toSet(), library.items.value.filter { it.folder == family })
        assertEquals(setOf(family), folders.folders.value)
    }

    @Test fun theFolderOfTheCameraCannotBeDeleted() {
        start()
        scrollAndTap("Mes dossiers")
        scrollAndTap("Appareil photo")
        waitFor("Tout choisir")
        compose.onNodeWithText("Supprimer ce dossier").assertDoesNotExist()
    }

    @Test fun oneFolderIsSortedOnItsOwn() {
        start()
        scrollAndTap("Mes dossiers")
        scrollAndTap("WhatsApp Images")
        tap("Trier ce dossier")
        waitFor("Encore 2 éléments")
        tap("Garder"); waitFor("Encore 1 élément")
        tap("Garder"); waitFor("C’est trié")
        assertEquals(setOf(3L, 4L), decisions.history.value.verdicts.keys.map { it.id }.toSet())
    }
}
