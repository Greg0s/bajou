package fr.bajou.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.SortScreen
import fr.bajou.app.ui.SortState
import fr.bajou.app.ui.SortViewModel
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeSortModeStore
import fr.bajou.core.testing.FakeWallStore
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Wall
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Looks at every frame while a photo leaves the pile. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class SwipeFlickerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun frame(): Bitmap {
        val view = compose.activity.window.decorView
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    /** The middle of the pile and what surrounds it, away from the words that come and go. */
    private fun Bitmap.pile(): IntArray {
        val (left, top) = width * 4 / 10 to height * 2 / 10
        val (wide, high) = width * 2 / 10 to height * 6 / 10
        return IntArray(wide * high).also { getPixels(it, 0, wide, left, top, wide, high) }
    }

    @Test fun nothingFlashesWhenTheNextPhotoTakesOver() {
        val library = FakeMediaLibrary(*(1L..6L).map { photo(it, "2026-08-0$it") }.toTypedArray())
        val store = FakeDecisionStore()
        val lot = LotId.Month(YearMonth.of(2026, 8))
        val screens = SortViewModel(Triage(library, store), Wall(library, store, FakeWallStore()), FakeSortModeStore(SortMode.OneByOne), lot)
        compose.setContent {
            // Wide photos: the shape a print takes before its picture is read is an upright one.
            CompositionLocalProvider(LocalMediaImages provides drawnImages) {
                val state by screens.state.collectAsState()
                SortScreen(lot, state, screens, {}, {})
            }
        }
        compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText("Encore 6 éléments")).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        // One frame at a time, as a flash lasts only one.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Garder").performClick()
        val frames = mutableListOf<IntArray>()
        val deadline = System.currentTimeMillis() + PATIENCE
        while (frames.size < 20 && System.currentTimeMillis() < deadline) {
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()
            // The decision is saved away from the main thread.
            Thread.sleep(5)
            if (screens.state.value.let { it is SortState.Sorting && it.left == 5 }) frames += frame().pile()
        }
        assertEquals("the second photo took over", 20, frames.size)
        // The state changes one frame before the screen, whose photo has already gone.
        val flashes = frames.indices.filter { i -> frames[i].indices.count { frames[i][it] != frames.last()[it] } > frames[i].size / 100 }
        assertEquals("frames unlike the last one", emptyList<Int>(), flashes)
    }
}
