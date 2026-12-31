package fr.bajou.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeSortModeStore
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Verdict
import fr.bajou.data.MediaImages
import fr.bajou.data.MediaRequests
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Sorts a month at a glance like a person, on an in-memory library. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class GridFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val store = FakeDecisionStore()
    private val modes = FakeSortModeStore()
    private val verdicts get() = store.history.value.verdicts
    private val closeLooks = AtomicInteger()
    private val images = object : MediaImages {
        override suspend fun load(item: MediaItem, side: Int): Bitmap? = drawnImages.load(item, side)
        override suspend fun sharpest(item: MediaItem): Bitmap? { closeLooks.incrementAndGet(); return load(item, 1600) }
    }
    private val nothing = object : MediaRequests {
        override fun trash(items: List<MediaItem>) = error("Sorting deletes nothing")
        override fun edit(items: List<MediaItem>) = error("Sorting changes nothing")
    }

    private fun open(vararg photos: MediaItem) {
        val services = testServices(FakeMediaLibrary(*photos), store, nothing, modes = modes, images = images)
        compose.setContent { AppTheme { Navigation(services, false) {} } }
        tap("Trier les photos d’août 2026")
    }
    private fun waitFor(text: String) = compose.waitUntil(text, PATIENCE) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) { waitFor(text); compose.waitForIdle(); compose.onNodeWithText(text).performClick() }
    private fun picture(day: Int) = compose.onNodeWithContentDescription("Photo du $day août 2026")
    private fun days(vararg days: Int) = days.map { photo(it.toLong(), "2026-08-%02d".format(it)) }.toTypedArray()

    @Test fun whatIsTouchedIsDiscardedAndTheRestKeptAtOnce() {
        val (a, b, c) = days(1, 2, 3)
        open(a, b, c)
        waitFor("Tout garder")
        picture(2).performClick(); waitFor("Garder 2, jeter 1")
        picture(3).performClick(); waitFor("Garder 1, jeter 2")
        picture(3).performClick(); waitFor("Garder 2, jeter 1")
        tap("Garder 2, jeter 1"); waitFor("Août 2026 est rangé")
        assertEquals(mapOf(a.key to Verdict.Keep, b.key to Verdict.Discard, c.key to Verdict.Keep), verdicts)
        tap("Revenir à la grille"); waitFor("Garder 2, jeter 1")
        compose.waitForIdle()
        assertEquals("the person's own choices stay", mapOf(b.key to Verdict.Discard, c.key to Verdict.Keep), verdicts)
        assertEquals("the month is open again", emptySet<Any>(), store.history.value.sortedMonths)
    }

    @Test fun nothingIsKeptBeforeTheEndWasSeen() {
        open(*List(120) { photo(it + 1L, "2026-08-10") }.toTypedArray())
        waitFor("Touche ce que tu veux jeter. Appui long pour agrandir.")
        compose.onNodeWithText("Tout garder").assertDoesNotExist()
        var steps = 0
        while (compose.onAllNodes(hasText("Tout garder")).fetchSemanticsNodes().isEmpty()) {
            assertTrue("reaches the end", steps++ < 20)
            compose.onNode(hasText("Voir la suite", substring = true)).performClick()
            compose.waitForIdle()
        }
        assertTrue("page after page, not at once: $steps", steps > 3)
        assertEquals(emptyMap<Any, Any>(), verdicts)
    }

    @Test fun choicesFollowFromOneWayToTheOther() {
        val (a, b, c) = days(1, 2, 3)
        open(a, b, c)
        waitFor("Tout garder")
        picture(3).performClick(); waitFor("Garder 2, jeter 1")
        tap("Une par une"); waitFor("Encore 2 éléments")
        assertEquals("remembered for the next month", SortMode.OneByOne, modes.mode.value)
        compose.waitForIdle()
        picture(2).assertIsDisplayed()
        tap("Jeter"); waitFor("Encore 1 élément")
        tap("Grille"); waitFor("Garder 1, jeter 2")
        assertEquals(SortMode.Grid, modes.mode.value)
        compose.onAllNodes(hasStateDescription("Jeter")).fetchSemanticsNodes().let { assertEquals(2, it.size) }
        tap("Garder 1, jeter 2"); waitFor("Août 2026 est rangé")
        assertEquals(mapOf(a.key to Verdict.Keep, b.key to Verdict.Discard, c.key to Verdict.Discard), verdicts)
    }

    @Test fun touchingTheLastOneDoesNotCloseTheGrid() {
        val (a, b) = days(1, 2)
        open(a, b)
        waitFor("Tout garder")
        picture(1).performClick(); waitFor("Garder 1, jeter 1")
        picture(2).performClick(); waitFor("Tout jeter")
        compose.waitUntil(PATIENCE) { verdicts.size == 2 }
        compose.waitForIdle()
        picture(1).performClick(); waitFor("Garder 1, jeter 1")
        tap("Garder 1, jeter 1"); waitFor("Août 2026 est rangé")
        assertEquals(mapOf(a.key to Verdict.Keep, b.key to Verdict.Discard), verdicts)
    }

    @Test fun aLongPressEnlargesAndFingersSlideOrZoom() {
        val (a, b) = days(1, 2)
        open(a, b)
        waitFor("Tout garder")
        picture(2).performTouchInput { longClick() }
        compose.waitUntil(PATIENCE) { compose.onAllNodes(hasContentDescription("Revenir à la grille")).fetchSemanticsNodes().isNotEmpty() }
        waitFor("2 août 2026, 4,0\u00A0Mo")
        val page = { day: Int -> compose.onAllNodes(hasContentDescription("Photo du $day août 2026")).let { it[it.fetchSemanticsNodes().lastIndex] } }
        page(2).performTouchInput { pinch(center - Offset(50f, 0f), center - Offset(300f, 0f), center + Offset(50f, 0f), center + Offset(300f, 0f)) }
        compose.waitUntil("a sharper picture is read", PATIENCE) { compose.waitForIdle(); closeLooks.get() == 1 }
        page(2).performTouchInput { swipeLeft(startX = centerX + 100, endX = centerX - 100) }
        compose.waitForIdle()
        compose.onNodeWithText("2 août 2026, 4,0\u00A0Mo").assertExists()
        page(2).performTouchInput { pinch(center - Offset(300f, 0f), center - Offset(20f, 0f), center + Offset(300f, 0f), center + Offset(20f, 0f)) }
        compose.waitForIdle()
        page(2).performTouchInput { swipeLeft() }
        waitFor("1 août 2026, 4,0\u00A0Mo")
        tap("Jeter"); waitFor("Garder finalement")
        compose.onNodeWithContentDescription("Revenir à la grille").performClick()
        waitFor("Garder 1, jeter 1")
        compose.waitUntil(PATIENCE) { verdicts == mapOf(a.key to Verdict.Discard) }
    }

    @Test fun zoomingInOneByOneIsNotADecision() {
        modes.mode.value = SortMode.OneByOne
        val (a, b) = days(1, 2)
        open(a, b)
        waitFor("Encore 2 éléments")
        compose.waitForIdle()
        picture(2).performTouchInput { pinch(center - Offset(50f, 0f), center - Offset(300f, 0f), center + Offset(50f, 0f), center + Offset(300f, 0f)) }
        compose.waitUntil(PATIENCE) { compose.waitForIdle(); closeLooks.get() == 1 }
        picture(2).performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals("a finger moves the enlarged photo", emptyMap<Any, Any>(), verdicts)
        tap("Garder"); waitFor("Encore 1 élément")
        assertEquals(mapOf(b.key to Verdict.Keep), verdicts)
        compose.waitForIdle()
        picture(1).performTouchInput { swipeRight() }; waitFor("Août 2026 est rangé")
        assertEquals("the next photo is whole again, and swipes as usual", mapOf(a.key to Verdict.Keep, b.key to Verdict.Keep), verdicts)
    }
}
