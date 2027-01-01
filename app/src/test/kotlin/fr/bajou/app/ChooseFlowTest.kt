package fr.bajou.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.Pictures
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.Verdict
import fr.bajou.data.DevicePhotoReader
import fr.bajou.data.MediaRequests
import fr.bajou.data.PrintStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** From the tile to the review screen, with the real search and the real face detection. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class ChooseFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val solo = DrawnSeries(1, "2026-08-20", Pictures.solo)
    private val family = DrawnSeries(10, "2026-08-10", Pictures.family)
    private val alone = photo(20, "2026-08-01")
    private val library = FakeMediaLibrary(*(solo.photos + family.photos + alone).toTypedArray())
    private val store = FakeDecisionStore()

    private fun start() {
        val images = picturesOf(solo, family)
        val requests = object : MediaRequests {
            override fun trash(items: List<MediaItem>) = error("Choosing never sends anything to the trash")
            override fun edit(items: List<MediaItem>) = error("Choosing never edits a file")
        }
        val reader = DevicePhotoReader(images, PrintStore(ApplicationProvider.getApplicationContext<Context>(), name = null))
        val services = testServices(library, store, requests, images = images, photoReader = reader)
        compose.setContent { AppTheme { Navigation(services, false) {} } }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()
    private fun choice(number: Int) = compose.onNodeWithContentDescription("Photo $number")
    private fun waitFor(text: String) = compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun verdicts(series: DrawnSeries) = series.photos.map { store.history.value.verdicts[it.key] }

    /** They are saved in the background, and the screen moves on without waiting for that. */
    private fun waitForVerdicts(series: DrawnSeries, expected: List<Verdict>) {
        runCatching { compose.waitUntil(PATIENCE) { verdicts(series) == expected } }
        assertEquals(expected, verdicts(series))
    }

    @Test fun keepsSeveralUndoesAndReviews() {
        start()
        waitFor("2 séries")
        compose.onNodeWithText("Doublons").performScrollTo().performClick()
        waitFor("Le même visage sur 5 photos")
        compose.onNodeWithText("1 / 2").assertExists()
        compose.onNodeWithText("Touche les photos à garder").assertIsNotEnabled()
        choice(1).performClick(); choice(2).performClick(); choice(5).performClick()
        waitFor("Garder 3, jeter 2")
        choice(2).performClick()
        choice(1).assertIsOn(); choice(2).assertIsOff()
        tap("Garder 2, jeter 3")

        waitFor("Une ligne par personne")
        compose.onNodeWithText("2 / 2").assertExists()
        val (keep, discard) = Verdict.Keep to Verdict.Discard
        waitForVerdicts(solo, listOf(keep, discard, discard, discard, keep))

        tap("Annuler")
        waitFor("Garder 2, jeter 3")
        compose.waitUntil(PATIENCE) { verdicts(solo).all { it == null } }
        choice(5).performClick()
        tap("Garder 1, jeter 4")

        waitFor("Une ligne par personne")
        choice(3).performClick()
        waitFor("Photo 3 en entier")
        tap("Garder 1, jeter 3")
        waitFor("C’est choisi")
        waitForVerdicts(solo, listOf(keep, discard, discard, discard, discard))
        waitForVerdicts(family, listOf(discard, discard, keep, discard))
        tap("Vérifier avant de jeter")
        waitFor("Mettre 7 éléments à la corbeille")
    }

    @Test fun laterDecidesNothing() {
        start()
        waitFor("2 séries")
        compose.onNodeWithText("Doublons").performScrollTo().performClick()
        waitFor("Le même visage"); tap("Plus tard")
        waitFor("Une ligne par personne"); tap("Plus tard")
        waitFor("2 séries t’attendent")
        assertEquals(emptyMap<Any, Any>(), store.history.value.verdicts)
    }

    @Test fun holdingShowsTheWholePhotoWithoutChoosingIt() {
        start()
        waitFor("2 séries")
        compose.onNodeWithText("Doublons").performScrollTo().performClick()
        waitFor("Le même visage")
        choice(2).performTouchInput { longClick() }
        compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText("Photo 2")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Photo 2").performClick()
        compose.waitForIdle()
        choice(2).assertIsOff()
        compose.onNodeWithText("Touche les photos à garder").assertIsNotEnabled()
    }
}
