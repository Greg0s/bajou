package fr.bajou.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.CURTAIN
import fr.bajou.app.ui.Curtain
import fr.bajou.app.ui.CurtainLayer
import fr.bajou.app.ui.LocalCurtain
import fr.bajou.app.ui.Navigation
import fr.bajou.app.ui.ROOM_PANEL
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import fr.bajou.data.MediaRequests
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The opening of the app: pleasant, and never a reason to wait. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class CurtainTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val curtain = Curtain()
    private val slow = "Je retrouve tes photos…"

    private fun start() {
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme { Box(Modifier.fillMaxSize().background(Color.Black)) { CurtainLayer(curtain) } } }
        after(32)
    }

    private fun after(millis: Long) { compose.mainClock.advanceTimeBy(millis); compose.waitForIdle() }
    private fun curtains(count: Int) = compose.onAllNodesWithTag(CURTAIN).assertCountEquals(count)
    private fun picture(name: String) = compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", RoborazziOptions(recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5)))

    @Test fun itLeavesAsSoonAsTheAppIsReady() {
        start()
        curtain.takeOver(null)
        curtain.ready = true
        after(550)
        curtains(0)
    }

    @Test fun itStaysWhileAndroidShowsItsOwnPicture() {
        start()
        curtain.ready = true
        after(300)
        curtains(1)
        curtain.takeOver(Rect(0f, 0f, 0f, 0f))
        after(550)
        curtains(0)
    }

    @Test fun itLeavesEvenIfAndroidNeverShowsItsPicture() {
        start()
        curtain.ready = true
        after(1_100)
        curtains(0)
    }

    @Test fun aQuickOpeningSaysNothing() {
        start()
        curtain.takeOver(null)
        picture("opening")
        after(400)
        curtain.ready = true
        repeat(12) { after(50); compose.onAllNodesWithText(slow).assertCountEquals(0) }
    }

    @Test fun aSlowOpeningSaysWhatGoesOn() {
        start()
        curtain.takeOver(null)
        after(2_000)
        compose.onAllNodesWithText(slow).assertCountEquals(1)
        picture("opening-slow")
        curtain.ready = true
        after(550)
        curtains(0)
    }

    @Test fun bajouLandsOnTheOneOfTheRoom() {
        val none = object : MediaRequests {
            override fun trash(items: List<MediaItem>) = error("Nothing to discard here")
            override fun edit(items: List<MediaItem>) = error("Nothing to change here")
        }
        val services = testServices(FakeMediaLibrary(photo(1, "2026-08-01")), FakeDecisionStore(), none)
        compose.setContent {
            AppTheme { CompositionLocalProvider(LocalCurtain provides curtain) { Navigation(services, false, onReady = { curtain.ready = true }) {} } }
        }
        compose.waitUntil(PATIENCE) { curtain.ready && curtain.landing != null }
        compose.waitForIdle()
        val screen = compose.activity.window.decorView
        val (left, right) = curtain.landing!!(Size(screen.width.toFloat(), screen.height.toFloat()))
        val panelTop = with(compose.density) { compose.onNodeWithTag(ROOM_PANEL, useUnmergedTree = true).getBoundsInRoot().top.toPx() }
        assertTrue("ears at $left and $right", left.x > 0 && left.x < right.x && right.x < screen.width)
        assertTrue("ears at $left, panel at $panelTop", left.y > 0 && left.y < panelTop)
    }
}
