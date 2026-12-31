package fr.bajou.app

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.IntentSender
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.Navigation
import fr.bajou.app.ui.NextStep
import fr.bajou.app.ui.SortScreen
import fr.bajou.app.ui.SortViewModel
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeSortModeStore
import fr.bajou.core.testing.FakeWallStore
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.Wall
import fr.bajou.data.MediaRequests
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Goes through the real screens and models like a person, on an in-memory library. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class SortingFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val first = photo(3, "2026-08-20")
    private val second = photo(2, "2026-08-10")
    private val third = photo(1, "2026-08-01")
    private val library = FakeMediaLibrary(third, first, second)
    private val store = FakeDecisionStore()
    private val walls = FakeWallStore()
    private val modes = FakeSortModeStore(SortMode.OneByOne)
    private val verdicts get() = store.history.value.verdicts

    /** Answers for the system trash: the files leave the library, as if the person had accepted. */
    private val system = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                library.remove(*requested.toTypedArray())
                dispatchResult(requestCode, Activity.RESULT_OK, null)
            }
        }
    }
    private var requested = emptyList<MediaItem>()

    private fun start() = compose.setContent {
        val requests = object : MediaRequests {
            override fun trash(items: List<MediaItem>): IntentSender {
                requested = items
                return PendingIntent.getActivity(compose.activity, 0, Intent(), PendingIntent.FLAG_IMMUTABLE).intentSender
            }
            override fun edit(items: List<MediaItem>) = error("Sorting never edits a file")
        }
        val services = testServices(library, store, requests, walls = walls, modes = modes)
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides system) { AppTheme { Navigation(services, false) {} } }
    }
    private val darkIcons get() = WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView).isAppearanceLightStatusBars
    private fun tap(text: String) = compose.onNodeWithText(text).performClick()
    private fun picture(day: Int) = compose.onNodeWithContentDescription("Photo du $day août 2026")
    private fun waitFor(vararg anyOf: String) =
        compose.waitUntil(PATIENCE) { anyOf.any { compose.onAllNodes(hasText(it)).fetchSemanticsNodes().isNotEmpty() } }

    /** The wall is read away from the main thread: what hangs is saved a moment after the tap. */
    private fun waitForWall(vararg photos: MediaItem) = compose.waitUntil("the wall holds ${photos.map { it.name }}", PATIENCE) {
        // Lets the main thread save: reading the store alone does not.
        compose.waitForIdle()
        walls.hung.value == photos.map { it.key }
    }

    /** The screen follows the store a moment later: a tap before that is about the photo still shown. */
    private fun waitFor(node: SemanticsMatcher) = compose.waitUntil(node.description, PATIENCE) { compose.onAllNodes(node).fetchSemanticsNodes().isNotEmpty() }

    @Test fun sortUndoAndReview() {
        start()
        waitFor("Trier les photos d’août 2026")
        tap("Trier les photos d’août 2026")
        waitFor("Encore 3 éléments")
        compose.onNodeWithText("Annuler").assertIsNotEnabled()
        tap("Jeter"); waitFor("Encore 2 éléments")
        tap("Garder"); waitFor("Encore 1 élément")
        tap("Annuler"); waitFor("Encore 2 éléments")
        assertEquals(mapOf(first.key to Verdict.Discard), verdicts)
        tap("Jeter"); waitFor("Encore 1 élément")
        tap("Garder"); waitFor("Août 2026 est rangé")
        tap("Vérifier avant de jeter")
        waitFor("Mettre 2 éléments à la corbeille")
        compose.onAllNodes(hasStateDescription("Jeter"))[0].performClick()
        waitFor("Mettre 1 élément à la corbeille")
        assertEquals("taken back from the review", Verdict.Keep, verdicts[first.key])
        compose.onNodeWithContentDescription("Retour").performClick()
        waitFor("Vérifier 1 élément à jeter")
        tap("Trier"); waitFor("1 mois déjà trié")
    }

    @Test fun homeIsCalmOnceTheTrashIsConfirmed() {
        start()
        waitFor("Trier les photos d’août 2026")
        tap("Trier les photos d’août 2026")
        waitFor("Encore 3 éléments")
        tap("Jeter"); waitFor("Encore 2 éléments")
        tap("Garder"); waitFor("Encore 1 élément")
        tap("Garder"); waitFor("Août 2026 est rangé")
        assertEquals("light icons on the dark room", false, darkIcons)
        tap("Vérifier avant de jeter"); waitFor("Mettre 1 élément à la corbeille")
        compose.waitForIdle()
        assertEquals("dark icons on the light list", true, darkIcons)
        tap("Mettre 1 élément à la corbeille")
        waitFor("1 élément est dans la corbeille. Tu peux le récupérer pendant 30 jours.")
        compose.waitForIdle()
        assertEquals("light icons again, on the same screen", false, darkIcons)
        assertEquals(listOf(first), requested)
        tap("Terminer")
        waitFor("Tout est trié")
        compose.onNodeWithText("24,0\u00A0Go libres").assertExists()
    }

    @Test fun aKeptPhotoCanHangOnTheWall() {
        start()
        waitFor("Trier les photos d’août 2026")
        tap("Trier les photos d’août 2026")
        waitFor("Encore 3 éléments")
        tap("Garder"); waitFor("Encore 2 éléments")
        tap("Garder"); waitFor("Encore 1 élément")
        tap("Garder"); waitFor("Un livre de plus sur l’étagère.", "Tout l’ancien est trié : la pièce s’allume.")
        tap("Terminer"); waitFor("Tout est bon.")
        compose.onNodeWithText("Changer").assertDoesNotExist()

        compose.onNodeWithContentDescription("Cadre vide").performClick()
        waitFor("Accrocher une photo")
        picture(10).performClick()
        waitForWall(second)
        compose.onNodeWithContentDescription("Fermer").performClick()
        waitFor(hasContentDescription("Photo du 10 août 2026, au mur"))

        val frame = compose.onNodeWithContentDescription("Photo du 10 août 2026, au mur")
        frame.performClick()
        compose.onNodeWithText("Changer").assertExists()
        compose.waitUntil("the offer goes away on its own", PATIENCE) {
            compose.mainClock.advanceTimeBy(1_000)
            compose.onAllNodes(hasText("Changer")).fetchSemanticsNodes().isEmpty()
        }
        frame.performClick()
        tap("Changer"); waitFor("Changer cette photo")
        picture(20).performClick()
        waitForWall(first)
        waitFor(hasContentDescription("Photo du 20 août 2026") and isOn())
        tap("Décrocher")
        waitForWall()
        compose.waitForIdle()
        compose.onNodeWithText("Changer cette photo").assertDoesNotExist()
    }

    @Test fun aFeatureCanKeepTheFileAndOfferTheNextStep() {
        var opened: List<Long>? = null
        val screens = SortViewModel(Triage(library, store), Wall(library, store, walls), modes, LotId.Month(YearMonth.of(2026, 8)))
        compose.setContent {
            CompositionLocalProvider(LocalMediaImages provides drawnImages) {
                val state by screens.state.collectAsState()
                SortScreen(
                    LotId.Month(YearMonth.of(2026, 8)), state, screens, {}, {},
                    whileSorting = listOf { _, keep -> Button(keep) { Text("Famille") } }, next = listOf(NextStep(R.string.compress_kept_files, R.drawable.ic_shrink) { opened = it }),
                )
            }
        }
        waitFor("Encore 3 éléments")
        tap("Famille"); waitFor("Encore 2 éléments")
        tap("Annuler"); waitFor("Encore 3 éléments")
        tap("Famille"); waitFor("Encore 2 éléments")
        tap("Jeter"); waitFor("Encore 1 élément")
        tap("Famille"); waitFor("2 éléments gardés")
        tap("Alléger ce que je garde")
        assertEquals(listOf(first.id, third.id), opened)
    }

    @Test fun aShortSwipeDecidesNothing() {
        start()
        waitFor("Trier les photos d’août 2026")
        tap("Trier les photos d’août 2026")
        waitFor("Encore 3 éléments")
        picture(20).performTouchInput { swipeRight(startX = centerX, endX = centerX + width * 0.2f, durationMillis = 1_000) }
        compose.waitForIdle()
        compose.onNodeWithText("Encore 3 éléments").assertExists()
        assertEquals(emptyMap<Any, Any>(), verdicts)
    }

    @Test fun swipeRightKeepsAndLeftDiscards() {
        start()
        waitFor("Trier les photos d’août 2026")
        tap("Trier les photos d’août 2026")
        waitFor("Encore 3 éléments")
        picture(20).performTouchInput { swipeRight() }; waitFor("Encore 2 éléments")
        picture(10).performTouchInput { swipeLeft() }; waitFor("Encore 1 élément")
        assertEquals(mapOf(first.key to Verdict.Keep, second.key to Verdict.Discard), verdicts)
    }
}
