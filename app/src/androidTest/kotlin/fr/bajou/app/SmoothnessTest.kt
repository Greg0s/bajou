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
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import fr.bajou.core.triage.SortMode
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the living room and a scrolled grid cost. The job log prints the figures under "Bajou": compare them before and after a change, never with a phone,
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

    private fun watched(work: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val app = listOf(FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION, FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION)
            frames += app.sumOf { metrics.getMetric(it) } / 1e6
        }
        val watcher = HandlerThread("frames").apply { start() }
        scenario.onActivity { it.window.addOnFrameMetricsAvailableListener(listener, Handler(watcher.looper)) }
        work()
    }

    /** Only measured: how fast it is on this machine says nothing of a phone. */
    @Test fun aMonthScrollsInAGrid() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val photo = instrumentation.context.assets.open("photo.jpg").use { it.readBytes() }
        runBlocking { (instrumentation.targetContext.applicationContext as MainApplication).services.sortModes.save(SortMode.Grid) }
        try {
            repeat(36) { SharedStorage.addPhoto(GRID_FOLDER, "grid-$it.jpg", photo) }
            watched {
                checkNotNull(device.wait(Until.findObject(By.textContains("Trier les photos")), 20_000)) { "Nothing to sort" }.click()
                checkNotNull(device.wait(Until.findObject(By.textContains("Voir la suite")), 20_000)) { "No grid" }
                Thread.sleep(2_000)
                val finger = thread { repeat(6) { device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 5, device.displayWidth / 2, device.displayHeight / 5, 20) } }
                report("grid", 6)
                finger.join()
                checkNotNull(device.wait(Until.findObject(By.text("Tout garder")), 20_000)) { "The end is never seen" }
            }
        } finally {
            SharedStorage.deleteFolders(GRID_FOLDER)
        }
    }

    @Test fun aQuietRoomStopsDrawing() {
        watched {
            report("opening", 5)
            report("home", 6)
            Thread.sleep(28_000)
            assertTrue("a phone left alone draws nothing", report("left alone", 3) < 10)
        }
    }

    private companion object { const val GRID_FOLDER = "DCIM/GridTest/" }
}
