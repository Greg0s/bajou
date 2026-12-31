package fr.bajou.app

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.app.ui.ROOM_PANEL
import fr.bajou.app.ui.dayRoom
import fr.bajou.app.ui.frame
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeSortModeStore
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Verdict
import fr.bajou.data.MediaRequests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** How the screens move and what stays visible. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class MotionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val store = FakeDecisionStore()
    private val first = photo(3, "2026-08-20")
    private val noRequest = object : MediaRequests {
        override fun trash(items: List<MediaItem>) = error("Nothing to discard here")
        override fun edit(items: List<MediaItem>) = error("Nothing to change here")
    }
    private val sort = "Trier les photos d’août 2026"
    private fun waitFor(text: String) = compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun start() {
        val services = testServices(FakeMediaLibrary(photo(1, "2026-08-01"), first), store, noRequest, modes = FakeSortModeStore(SortMode.OneByOne))
        compose.setContent { AppTheme { Navigation(services, false) {} } }
        waitFor(sort)
        compose.waitForIdle()
    }

    @Test fun thePanelNeverHidesTheRoom() {
        start()
        val screen = compose.activity.window.decorView
        val panelTop = with(compose.density) { compose.onNodeWithTag(ROOM_PANEL, useUnmergedTree = true).getBoundsInRoot().top.toPx() }
        val framing = frame(dayRoom, screen.width.toFloat(), screen.height.toFloat(), panelTop)
        val roomBottom = framing.y + dayRoom.bottom * framing.scale
        assertTrue("the room ends at $roomBottom, the panel starts at $panelTop", roomBottom <= panelTop)
        assertTrue("the lights at the top stay on screen", framing.y + dayRoom.top * framing.scale >= 0)
    }

    @Test fun goingBackSlidesThePageUnderTheFingerWithoutShrinkingIt() {
        start()
        compose.onNodeWithText(sort).performClick()
        waitFor("Encore 2 éléments")
        compose.waitForIdle()
        val title = { compose.onNodeWithText("Août 2026").getBoundsInRoot() }
        val before = title()
        val back = compose.activity.onBackPressedDispatcher
        compose.runOnUiThread { back.dispatchOnBackStarted(BackEventCompat(0f, 900f, 0f, BackEventCompat.EDGE_LEFT)) }
        compose.waitForIdle()
        compose.runOnUiThread { back.dispatchOnBackProgressed(BackEventCompat(400f, 900f, 0.4f, BackEventCompat.EDGE_LEFT)) }
        compose.waitForIdle()
        val during = title()
        assertEquals("same size", before.width.value, during.width.value, 0.5f)
        assertEquals("as far as the finger", 412 * 0.4f, (during.left - before.left).value, 3f)
        compose.runOnUiThread { back.dispatchOnBackCancelled() }
        compose.waitForIdle()
        assertEquals(before.left.value, title().left.value, 0.5f)
    }

    @Test fun aDecisionIsKeptEvenIfTheScreenIsLeftWhileThePhotoFliesAway() {
        start()
        compose.onNodeWithText(sort).performClick()
        waitFor("Encore 2 éléments")
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Garder").performClick()
        compose.onNodeWithText("Garder").performClick()
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithContentDescription("Retour").performClick()
        compose.mainClock.autoAdvance = true
        waitFor(sort)
        compose.waitForIdle()
        assertEquals("once, for the first photo only", mapOf(first.key to Verdict.Keep), store.history.value.verdicts)
    }
}
