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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.core.compress.Metadata
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeCompressionEngine
import fr.bajou.core.testing.FakeCompressionStore
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeFolderStore
import fr.bajou.core.testing.FakeOriginalReplacer
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Goes through the real compression screens like a person, on an in-memory library. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class CompressFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val engine = FakeCompressionEngine()
    private val replacer = FakeOriginalReplacer()
    private val store = FakeCompressionStore()
    private val folders = FakeFolderStore()
    private val moved = ArrayList<Pair<Long, String>>()
    private val asked = ArrayList<Int>()
    private var answer = Activity.RESULT_OK

    private val system = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                dispatchResult(requestCode, answer, null)
            }
        }
    }

    private fun start(files: Int) = start(*Array(files) { photo(it + 1L) })

    private fun start(vararg files: MediaItem) {
        val requests = object : MediaRequests {
            override fun trash(items: List<MediaItem>) = error("Compression never asks to throw a file away")
            override fun edit(items: List<MediaItem>) = PendingIntent.getActivity(compose.activity, 0, Intent(), PendingIntent.FLAG_IMMUTABLE).intentSender.also { asked += items.size }
        }
        val library = FakeMediaLibrary(*files)
        val services = testServices(library, FakeDecisionStore(), requests, store, engine, replacer, folders = folders, mover = { item, folder -> moved += item.id to folder; item.copy(folder = folder) })
        compose.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides system) { AppTheme { Navigation(services, false) {} } } }
        waitFor("Alléger")
        compose.onNodeWithText("Alléger").performScrollTo().performClick()
        waitFor("Alléger, gagner", part = true)
    }

    private fun waitFor(text: String, part: Boolean = false) =
        compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText(text, substring = part)).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String, part: Boolean = false) = compose.onNodeWithText(text, substring = part).performClick()
    private fun scrollAndTap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
    private fun choose(name: String) = compose.onNodeWithContentDescription(name).performScrollTo().performClick()

    @Test fun compressesThenFreesTheOriginals() {
        engine.refused[3] = SkipReason.AlreadyLight
        start(3)
        tap("Plus léger")
        tap("Alléger, gagner", part = true)
        waitFor("6,0\u00A0Mo gagnés")
        compose.onNodeWithText("2 fichiers allégés.").assertExists()
        compose.onNodeWithText("1 : déjà assez léger").assertExists()
        assertEquals(listOf(1L, 2L), replacer.replaced.sorted())
        waitFor("Libérer 8,0\u00A0Mo maintenant")
        tap("Libérer 8,0\u00A0Mo maintenant")
        assertEquals("asks first", 8_000_000L, replacer.kept)
        tap("Supprimer")
        waitFor("8,0\u00A0Mo libérés")
        assertEquals(0L, replacer.kept)
        finishTheScene()
        waitFor("Rien à alléger")
    }

    /** Android forgets the agreements of the person when the app is stopped by force or the phone restarts. */
    @Test fun aFileCutShortIsRepairedOnceThePersonAgrees() {
        replacer.broken = photo(1)
        replacer.allowed = false
        val requests = object : MediaRequests {
            override fun trash(items: List<MediaItem>) = error("nothing to throw away")
            override fun edit(items: List<MediaItem>) = PendingIntent.getActivity(compose.activity, 0, Intent(), PendingIntent.FLAG_IMMUTABLE).intentSender.also { asked += items.size; replacer.allowed = true }
        }
        val services = testServices(FakeMediaLibrary(photo(1)), FakeDecisionStore(), requests, store, engine, replacer)
        compose.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides system) { AppTheme { Navigation(services, false) {} } } }
        waitFor("Un fichier à réparer")
        captureScreenRoboImage("src/test/screenshots/compress-cut.png", RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f)))
        tap("Réparer")
        compose.waitUntil(PATIENCE) { replacer.broken == null }
        assertEquals("Android asks about this file only", listOf(1), asked)
        compose.onNodeWithText("Un fichier à réparer").assertDoesNotExist()
    }

    private fun finishTheScene() {
        compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText("Terminer") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        tap("Terminer")
    }

    @Test fun whenThePhoneIsFullFreeingLeadsBackToTheRest() {
        replacer.space = 4_000_000
        start(3)
        tap("Alléger, gagner", part = true)
        waitFor("Libérer 4,0\u00A0Mo maintenant")
        tap("Libérer 4,0\u00A0Mo maintenant")
        tap("Supprimer")
        waitFor("4,0\u00A0Mo libérés")
        finishTheScene()
        waitFor("Continuer")
        tap("Continuer")
        waitFor("Alléger, gagner", part = true)
    }

    @Test fun nothingHappensWhenThePersonRefuses() {
        answer = Activity.RESULT_CANCELED
        start(2)
        tap("Alléger, gagner", part = true)
        compose.waitForIdle()
        assertEquals(listOf(2), asked)
        assertEquals(emptyList<Any>(), engine.asked)
        compose.onNodeWithText("Alléger, gagner", substring = true).assertExists()
    }

    @Test fun keepingTheOriginalsAsksNothingAndAddsCopies() {
        start(2)
        compose.onNodeWithText("Remplacés, puis 30 jours dans la corbeille").assertExists()
        tap("Garder les originaux")
        waitFor("Copies à côté", part = true)
        tap("Créer 2 copies allégées")
        waitFor("2 copies créées")
        assertEquals("no original is touched", emptyList<Int>() to emptyList<Long>(), asked to replacer.replaced)
        assertEquals(listOf(1L, 2L), replacer.copied.sorted())
        assertEquals("remembered", Originals.Keep, store.originals.value)
        tap("Terminer")
        waitFor("Rien à alléger")
    }

    @Test fun videosGoToTheirFolderAndPhotosStay() {
        runBlocking { folders.add("Pictures/Films/") }
        start(photo(1), video(2))
        compose.onAllNodes(hasText("Dossier d’origine")).assertCountEquals(2)
        compose.onNode(hasText("Vidéos") and hasText("Dossier d’origine")).performClick()
        waitFor("Où mettre les vidéos ?")
        tap("Films")
        waitFor("Toutes les vidéos allégées iront ici", part = true)
        compose.onNodeWithContentDescription("Retour").performClick()
        waitFor("Films")
        assertEquals("remembered", Outputs(videos = "Pictures/Films/"), store.outputs.value)
        tap("Alléger, gagner", part = true)
        waitFor("2 fichiers allégés.")
        assertEquals(listOf(2L to "Pictures/Films/"), moved)
    }

    @Test fun manyFilesAreAskedByGroups() {
        start(1_200)
        tap("Alléger, gagner", part = true)
        compose.waitUntil(PATIENCE) { replacer.replaced.size == 1_200 }
        assertEquals(listOf(1_000, 200), asked)
    }

    @Test fun aProSettingIsTunedNamedAndKept() {
        start(2)
        scrollAndTap("Mode pro")
        waitFor("Je fixe")
        choose("Je fixe : Poids")
        choose("Poids : 500\u00A0ko")
        choose("Date et lieu : Tout retirer")
        choose("Animation : Garder")
        compose.onNodeWithContentDescription("Date et lieu : Sans lieu").assertIsSelected()
        tap("Voir")
        compose.waitUntil(PATIENCE) { compose.onAllNodes(hasContentDescription("La même zone, allégée")).fetchSemanticsNodes().isNotEmpty() }
        tap("Zoom 3×")
        waitFor("Zoom 6×")
        tap("Revenir au réglage")
        waitFor("Je fixe")
        tap("Enregistrer")
        waitFor("Comment l’appeler ?")
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("Archives")) }
        tap("Enregistrer")
        waitFor("Archives")
        val saved = runBlocking { store.presets.first() }.last()
        assertEquals("Archives", saved.name)
        assertEquals(PhotoGoal.Weight(500_000) to Metadata.NoPlace, saved.settings.photo.run { goal to metadata })
        waitFor("500\u00A0ko au maximum", part = true)
        compose.onNodeWithText("Supprimer ce réglage").performScrollTo().performClick()
        tap("Supprimer")
        compose.waitUntil(PATIENCE) { runBlocking { store.presets.first() }.size == 2 }
    }

    private fun assertAbsent(text: String) = assertEquals(text, 0, compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size)

    @Test fun aVideoAloneOnlyHasVideoSettings() {
        start(photo(1), video(2))
        compose.onNodeWithText("Rapidité").assertExists()
        tap("Choisir")
        waitFor("Quoi alléger ?")
        compose.onNodeWithText("Vidéos").performClick()
        tap("Tout choisir")
        tap("Prendre 1 fichier", part = true)
        waitFor("1 fichier choisi")
        assertAbsent("Rapidité")
        scrollAndTap("Mode pro")
        waitFor("Images par seconde")
        assertAbsent("Photos")
        assertAbsent("Taille d’image")
    }

    @Test fun photosAloneOnlyHavePhotoSettings() {
        start(photo(1), photo(2))
        scrollAndTap("Mode pro")
        waitFor("Taille d’image")
        assertAbsent("Vidéos")
    }

    @Test fun photosAndVideosHaveBothSettings() {
        start(photo(1), video(2))
        scrollAndTap("Mode pro")
        waitFor("Taille d’image")
        tap("Vidéos")
        waitFor("Images par seconde")
    }

    @Test fun theChosenEffortIsUsed() {
        start(1)
        choose("Rapidité : Soigné")
        compose.onNodeWithContentDescription("Rapidité : Soigné").assertIsSelected()
        choose("Rapidité : Rapide")
        compose.waitUntil(PATIENCE) { store.effort.value == PhotoEffort.Fast }
        tap("Alléger, gagner", part = true)
        compose.waitUntil(PATIENCE) { engine.asked.isNotEmpty() }
        assertEquals(PhotoEffort.Fast, engine.asked.single().second.photo.effort)
    }

    @Test fun onlyThePickedFilesAreCompressed() {
        start(photo(1, "2026-08-01"), photo(2, "2026-08-02"), photo(3, "2026-06-10"), photo(4, "2026-06-11"))
        tap("Choisir")
        waitFor("Quoi alléger ?")
        compose.onNodeWithText("Choisis au moins un fichier").assertExists()
        compose.onNodeWithContentDescription("Choisir tout : Juin 2026").performClick()
        tap("Août 2026")
        compose.onAllNodes(hasContentDescription("Photo du", substring = true)).onFirst().performClick()
        tap("Prendre 3 fichiers", part = true)
        waitFor("3 fichiers choisis")
        tap("Alléger, gagner", part = true)
        compose.waitUntil(PATIENCE) { replacer.replaced.size == 3 }
        assertEquals(listOf(2L, 3L, 4L), replacer.replaced.sorted())
    }

    @Test fun pickingCanBeUndone() {
        start(3)
        tap("Choisir")
        waitFor("Quoi alléger ?")
        compose.onNodeWithContentDescription("Choisir tout : Août 2026").performClick()
        // Everything picked is the same as no choice.
        tap("Prendre 3 fichiers", part = true)
        waitFor("3 fichiers à alléger")
        tap("Choisir")
        tap("Août 2026")
        compose.onAllNodes(hasContentDescription("Photo du", substring = true)).onFirst().performClick()
        tap("Prendre 1 fichier", part = true)
        waitFor("1 fichier choisi")
        tap("Tout")
        waitFor("3 fichiers à alléger")
    }

    @Test fun someAreNeverOfferedAgain() {
        start(3)
        tap("Choisir")
        tap("Août 2026")
        compose.onAllNodes(hasContentDescription("Photo du", substring = true)).onFirst().performClick()
        tap("Ne plus proposer ce fichier")
        waitFor("1 fichier ne sera plus proposé")
        compose.waitUntil(PATIENCE) { store.leftAlone.keys.value.size == 1 }
        tap("Annuler")
        compose.waitUntil(PATIENCE) { store.leftAlone.keys.value.isEmpty() }

        compose.onNodeWithContentDescription("Choisir tout : Août 2026").performClick()
        tap("Ne plus proposer ces 3 fichiers")
        waitFor("3 fichiers ne seront plus proposés")
        assertEquals("no file was touched", emptyList<Long>(), replacer.replaced)
        compose.onNodeWithContentDescription("Retour").performClick()
        tap("Reproposer les 3 fichiers", part = true)
        waitFor("3 fichiers à alléger")
    }

    /** The weight guessed from the index can be wrong: only a real try tells whether a file gets lighter. */
    @Test fun theEffectScreenOnlyShowsFilesThatGetLighter() {
        engine.refused[1] = SkipReason.AlreadyLight
        engine.refused[3] = SkipReason.AlreadyLight
        start(photo(1, bytes = 10_000_000), photo(2, bytes = 8_000_000), photo(3, bytes = 6_000_000), photo(4, bytes = 4_000_000), photo(5, bytes = 100_000))
        scrollAndTap("Voir l’effet")
        waitFor("Allégée · 2,0\u00A0Mo")
        tap("Autre exemple")
        waitFor("Allégée · 1,0\u00A0Mo")
        tap("Autre exemple")
        waitFor("Allégée · 2,0\u00A0Mo")
    }

    @Test fun theEffectScreenSaysWhenNoFileGetsLighter() {
        engine.refused[1] = SkipReason.AlreadyLight
        engine.refused[2] = SkipReason.AlreadyLight
        start(2)
        scrollAndTap("Voir l’effet")
        waitFor("aucun de tes fichiers", part = true)
        compose.onNodeWithText("Autre exemple").assertDoesNotExist()
    }

    @Test fun theEffectScreenChangesTheChosenPreset() {
        start(2)
        scrollAndTap("Voir l’effet")
        compose.waitUntil(PATIENCE) { compose.onAllNodes(hasContentDescription("La même zone, allégée")).fetchSemanticsNodes().isNotEmpty() }
        choose("La même zone : Originale")
        compose.onNodeWithContentDescription("La même zone, originale").assertExists()
        choose("Réglage : Plus léger")
        tap("Garder ce réglage")
        waitFor("Environ 65 % de poids en moins", part = true)
    }
}
