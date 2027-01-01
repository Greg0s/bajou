package fr.bajou.app.dates

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.IntentSender
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.PATIENCE
import fr.bajou.app.testServices
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.app.ui.dates.LocalMapWork
import fr.bajou.core.details.SkipReason
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeDetails
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeSetAsideStore
import fr.bajou.core.testing.photo
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Goes through the real screens like a person, on files kept in memory. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class DatesFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val biarritz = GeoPoint(43.4806, -1.5569)
    private val placed = photo(1, "2026-08-12")
    private val lost = photo(2, "2026-08-12")
    private val lostToo = photo(3, "2026-08-12")
    private val alone = photo(4, "2026-06-01")
    private val received = photo(5, "2026-05-01", folder = "Pictures/WhatsApp/")
    private val all = listOf(placed, lost, lostToo, alone, received)
    private val details = FakeDetails(all, mapOf(placed to biarritz))
    private val placeless = FakeSetAsideStore()
    private var asked = emptyList<MediaItem>()
    private var accepts = true

    private val system = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                dispatchResult(requestCode, if (accepts) Activity.RESULT_OK else Activity.RESULT_CANCELED, null)
            }
        }
    }

    private val requests = object : MediaRequests {
        override fun trash(items: List<MediaItem>) = error("Nothing goes to the trash here")
        override fun edit(items: List<MediaItem>): IntentSender {
            asked = items
            return PendingIntent.getActivity(compose.activity, 0, Intent(), PendingIntent.FLAG_IMMUTABLE).intentSender
        }
    }

    private fun start() {
        val services = testServices(FakeMediaLibrary(*all.toTypedArray()), FakeDecisionStore(), requests, details = details, placeless = placeless)
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides system, LocalMapWork provides Dispatchers.Unconfined) {
                AppTheme { Navigation(services, false) {} }
            }
        }
    }

    private fun waitFor(text: String) = compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) { waitFor(text); compose.onAllNodes(hasText(text, substring = true)).onFirst().performClick() }
    private fun place(item: MediaItem) = details.files.value.getValue(item.key).place
    private fun date(item: MediaItem) = details.files.value.getValue(item.key).date?.exact

    @Test fun acceptsTheSuggestionThenChoosesATown() {
        start()
        waitFor("3 sans lieu")
        tap("Dates et lieux")
        waitFor("2 photos sans lieu")
        waitFor("une photo de Biarritz")
        accepts = false
        tap("Appliquer aux 2 éléments")
        compose.waitForIdle()
        assertNull("refused by the person", place(lost))
        accepts = true
        tap("Appliquer aux 2 éléments")
        waitFor("2 éléments modifiés")
        assertEquals(listOf(lost, lostToo), asked)
        assertEquals(biarritz, place(lost))
        assertEquals("the date did not move", lost.takenAt, date(lost))

        tap("Continuer")
        waitFor("1 photo sans lieu")
        tap("Choisir le lieu")
        waitFor("Choisir ce lieu")
        compose.onNode(hasSetTextAction()).performTextInput("saint etien")
        tap("Loire, France")
        compose.waitForIdle()
        tap("Choisir ce lieu")
        tap("Appliquer à 1 élément")
        waitFor("1 élément modifié")
        assertTrue(place(alone)!!.distanceKm(GeoPoint(45.43, 4.39)) < 3)
        tap("Continuer")
        waitFor("Toutes les photos prises avec ce téléphone ont un lieu.")
        assertNull("received pictures are never guessed", place(received))
    }

    @Test fun someCanBeLeftOutOrPutOff() {
        start()
        tap("Dates et lieux")
        tap("Photo par photo")
        compose.onAllNodes(isToggleable()).onFirst().performClick()
        waitFor("1 photo sans lieu")
        tap("Appliquer à 1 élément")
        waitFor("1 élément modifié")
        assertEquals(1, listOf(lost, lostToo).count { place(it) != null })
        tap("Continuer")
        waitFor("Biarritz")
        tap("Plus tard")
        waitFor("Aucune photo du même moment")
        tap("Plus tard")
        waitFor("Plus rien à compléter")
    }

    @Test fun someAreNeverSuggestedAgain() {
        start()
        tap("Dates et lieux")
        tap("Photo par photo")
        compose.onAllNodes(isToggleable()).onFirst().performClick()
        tap("Ne plus proposer cette photo")
        waitFor("1 photo ne sera plus proposée")
        assertEquals("only the chosen one", setOf(lostToo.key), placeless.keys.value)
        waitFor("1 photo sans lieu")
        tap("Annuler")
        waitFor("2 photos sans lieu")
        assertEquals(emptySet<Any>(), placeless.keys.value)

        tap("Ne plus proposer")
        waitFor("Aucune photo du même moment")
        tap("Ne plus proposer")
        waitFor("Reproposer les 3 photos laissées sans lieu")
        assertEquals("no file was touched", emptyList<MediaItem>(), asked)
        tap("Terminer")
        waitFor("Rien à compléter")
        tap("Dates et lieux")
        tap("Reproposer les 3 photos")
        waitFor("2 photos sans lieu")
    }

    @Test fun aFileMovedWhileMadeLighterIsStillNotSuggested() = runBlocking {
        placeless.add(setOf(lost.key))
        val moved = photo(9, "2026-08-12", folder = "Pictures/Light/")
        testServices(FakeMediaLibrary(*all.toTypedArray()), FakeDecisionStore(), requests, placeless = placeless).follow(lost.key, moved)
        assertTrue(moved.key in placeless.keys.value)
    }

    @Test fun changesFilesChosenByHand() {
        details.refused[lost.key] = SkipReason.Unsupported
        start()
        tap("Dates et lieux")
        tap("Autres photos")
        waitFor("Choisis au moins un élément")
        compose.onNodeWithText("Choisis au moins un élément").assertIsNotEnabled()
        tap("Tout choisir")
        tap("Continuer avec 3 éléments")
        waitFor("3 éléments choisis")
        waitFor("Plusieurs lieux")
        compose.onNodeWithText("Appliquer aux 3 éléments").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Modifier le lieu", useUnmergedTree = true).performScrollTo().performClick()
        tap("Retirer le lieu")
        waitFor("Retiré")
        tap("Appliquer aux 3 éléments")
        waitFor("2 éléments modifiés")
        waitFor("1 élément laissé intact")
        assertNull(place(placed))
        tap("Terminer")
        waitFor("Autres photos")
    }

    @Test fun movesADate() {
        start()
        tap("Dates et lieux")
        compose.onNodeWithContentDescription("Modifier la date", useUnmergedTree = true).performScrollTo().performClick()
        tap("Suivant")
        waitFor("gardent leur écart")
        tap("Choisir cette date")
        waitFor("Nouvelle date")
        compose.onNodeWithContentDescription("Modifier la date", useUnmergedTree = true).performScrollTo().performClick()
        tap("Retirer la date")
        waitFor("Sans date")
        tap("Appliquer aux 2 éléments")
        waitFor("2 éléments modifiés")
        assertNull(date(lost))
    }

    @Test fun repairsBeforeAnythingElse() {
        details.broken = listOf(lost)
        start()
        waitFor("1 fichier à réparer")
        tap("Dates et lieux")
        tap("Remettre comme avant")
        waitFor("2 photos sans lieu")
        assertEquals(listOf(lost), asked)
    }
}
