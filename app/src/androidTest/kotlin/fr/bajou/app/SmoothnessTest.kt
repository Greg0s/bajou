package fr.bajou.app

import android.Manifest
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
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
 * There is no Compose rule here on purpose: it stops the animations that never end.
 */
@RunWith(AndroidJUnit4::class)
class SmoothnessTest {
    @get:Rule val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )

    /** The other tests run without animations, which would make this one measure a picture. */
    @Before fun turnAnimationsOn() { skipTheMeeting(); animations("1") }
    @After fun turnAnimationsOff() = animations("0")

    private fun animations(scale: String) {
        val shell = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("settings put global animator_duration_scale $scale")
        ParcelFileDescriptor.AutoCloseInputStream(shell).use { it.readBytes() }
    }

    private val frames = ConcurrentLinkedQueue<Double>()

    private fun report(name: String, seconds: Int): Int {
        frames.clear()
        Thread.sleep(seconds * 1_000L)
        val times = frames.toList().sorted()
        if (times.isEmpty()) Log.i("Bajou", "$name: no frame")
        else Log.i("Bajou", "$name: ${times.size} frames in $seconds s, app thread median %.1f ms, 95%% under %.1f ms".format(times[times.size / 2], times[times.size * 95 / 100]))
        return times.size
    }

    @Test fun aQuietRoomStopsDrawing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                val app = listOf(FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION, FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION)
                frames += app.sumOf { metrics.getMetric(it) } / 1e6
            }
            val thread = HandlerThread("frames").apply { start() }
            scenario.onActivity { it.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
            report("opening", 5)
            report("home", 6)
            Thread.sleep(28_000)
            assertTrue("a phone left alone draws nothing", report("left alone", 3) < 10)
        }
    }
}
