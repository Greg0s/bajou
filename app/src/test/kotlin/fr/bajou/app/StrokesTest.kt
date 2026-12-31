package fr.bajou.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.Strokes
import fr.bajou.app.ui.detectStrokes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A finger that slides on Bajou strokes it. Anywhere else, it still scrolls the page. */
@RunWith(AndroidJUnit4::class)
class StrokesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val scroll = ScrollState(0)
    private var strokes = 0
    private var taps = 0

    /** Bajou is the top half of the page. */
    private fun touch(gesture: TouchInjectionScope.() -> Unit) {
        compose.setContent {
            Box(
                Modifier.size(300.dp).testTag("page")
                    .pointerInput(Unit) { detectTapGestures { taps++ } }
                    .pointerInput(Unit) { detectStrokes({ it.y < size.height / 2 }) { _, _, _ -> strokes++ } }
                    .verticalScroll(scroll),
            ) { Box(Modifier.fillMaxWidth().height(2_000.dp)) }
        }
        compose.onNodeWithTag("page").performTouchInput(gesture)
        compose.waitForIdle()
    }

    private fun TouchInjectionScope.slide(from: Float, to: Float) {
        down(Offset(centerX, height * from))
        repeat(20) { moveTo(Offset(centerX, height * (from + (to - from) * (it + 1) / 20))) }
        up()
    }

    @Test fun aFingerThatSlidesOnBajouStrokesIt() {
        touch { slide(0.45f, 0.05f) }
        assertTrue(strokes > 10)
        assertEquals("the page must not move under the hand", 0, scroll.value)
        assertEquals(0, taps)
    }

    @Test fun aFingerThatSlidesElsewhereScrolls() {
        touch { slide(0.95f, 0.6f) }
        assertEquals(0, strokes)
        assertTrue(scroll.value > 0)
    }

    @Test fun aTapStaysATap() {
        touch { click(Offset(centerX, height * 0.2f)) }
        assertEquals(1, taps)
        assertEquals(0, strokes)
    }

    @Test fun heartsComeNowAndThen() {
        val strokes = Strokes(30f)
        // Two seconds of a quick hand.
        val felt = List(120) { strokes.slide(25f, it * 16L) }
        assertTrue(felt.count { it.heart } in 2..4)
        assertTrue(felt.count { it.tick } in 40..100)
        assertTrue("a hand that barely moves brings none", List(20) { Strokes(30f).slide(1f, it * 16L) }.none { it.heart || it.tick })
    }
}
