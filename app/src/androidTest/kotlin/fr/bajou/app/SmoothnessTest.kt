package fr.bajou.app

import android.Manifest
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the living room costs. The job log prints the figures under "Bajou": compare them before and after a change, never with a phone,
 * as the emulator draws without a graphics chip. Only the work of the app's own thread is counted.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SmoothnessTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    /** The other tests run without animations, which would make this one measure a picture. */
    @Before fun turnAnimationsOn() = animations("1")
    @After fun turnAnimationsOff() = animations("0")

    private fun animations(scale: String) {
        val shell = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("settings put global animator_duration_scale $scale")
        ParcelFileDescriptor.AutoCloseInputStream(shell).use { it.readBytes() }
    }

    @Test fun openingTheApp() {
        val times = List(6) {
            val start = SystemClock.elapsedRealtime()
            ActivityScenario.launch(MainActivity::class.java).use { screen.waitUntilAtLeastOneExists(hasText("Routines"), 30_000) }
            SystemClock.elapsedRealtime() - start
        }
        Log.i("Bajou", "opened 6 times: $times ms")
    }

    private val frames = ConcurrentLinkedQueue<Double>()

    private fun report(name: String): Int {
        val times = frames.toList().sorted()
        frames.clear()
        if (times.isEmpty()) Log.i("Bajou", "$name: no frame")
        else Log.i("Bajou", "$name: ${times.size} frames, app thread median %.1f ms, 95%% under %.1f ms".format(times[times.size / 2], times[times.size * 95 / 100]))
        return times.size
    }

    @Test fun aQuietRoomStopsDrawing() {
        val start = SystemClock.elapsedRealtime()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            screen.waitUntilAtLeastOneExists(hasText("Routines"), 30_000)
            Log.i("Bajou", "home shown after ${SystemClock.elapsedRealtime() - start} ms")
            val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                val app = listOf(FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION, FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION)
                frames += app.sumOf { metrics.getMetric(it) } / 1e6
            }
            val thread = HandlerThread("frames").apply { start() }
            scenario.onActivity { it.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
            report("opening")
            Thread.sleep(6_000)
            report("home, 6 s")
            for (round in 1..3) {
                screen.onNodeWithText("Routines").performScrollTo().performClick()
                screen.waitUntilAtLeastOneExists(hasContentDescription("Retour"), 10_000)
                Thread.sleep(1_000)
                screen.onNodeWithContentDescription("Retour").performClick()
                screen.waitUntilAtLeastOneExists(hasText("Alléger"), 10_000)
                Thread.sleep(1_000)
            }
            report("pages")
            Thread.sleep(33_000)
            report("falling asleep")
            Thread.sleep(3_000)
            assertTrue("a phone left alone draws nothing", report("asleep, 3 s") < 10)
        }
    }
}
