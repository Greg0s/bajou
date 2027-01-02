package fr.bajou.app

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import fr.bajou.app.routines.RoutineReceiver
import fr.bajou.app.routines.RoutineScheduler
import fr.bajou.core.media.MediaItem
import fr.bajou.core.routines.Routine
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Each routine woken up by the real Android, on a photo that belongs to another app, without a single question. */
@RunWith(AndroidJUnit4::class)
class RoutinesTest {
    @get:Rule val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
        Manifest.permission.POST_NOTIFICATIONS,
    )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as MainApplication
    private val routines = app.services.routines
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val original = instrumentation.context.assets.open("photo.jpg").use { it.readBytes() }

    @Before fun allow() {
        skipTheMeeting()
        shell("appops set ${app.packageName} MANAGE_MEDIA allow")
        await("access") { routines.access.silent }
    }

    @After fun clean() {
        for (routine in Routine.entries) routines.turn(routine, false)
        app.clock = Instant::now
        notifications.cancelAll()
        shell("rm -f $PHOTO")
        assertNull("photo still indexed", scan())
        shell("appops set ${app.packageName} MANAGE_MEDIA default")
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }

    private fun await(what: String, seconds: Int = 30, ready: () -> Boolean) {
        repeat(seconds * 5) { if (ready()) return; Thread.sleep(200) }
        throw AssertionError("Still waiting for: $what. Notifications: ${texts()}")
    }

    private fun scan(): Uri? {
        var found: Uri? = null
        val scanned = CountDownLatch(1)
        MediaScannerConnection.scanFile(app, arrayOf(PHOTO), null) { _, uri -> found = uri; scanned.countDown() }
        assertTrue("not scanned", scanned.await(20, TimeUnit.SECONDS))
        return found
    }

    /** Copied by the shell, so that the photo does not belong to the app, like the ones taken by the camera. */
    private fun addPhoto(): MediaItem {
        val source = File(app.getExternalFilesDir(null), "routine-test.jpg").apply { writeBytes(original) }
        shell("mkdir -p /sdcard/DCIM/Camera")
        shell("cp $source $PHOTO")
        checkNotNull(scan()) { "photo not indexed" }
        return runBlocking { app.services.library.items.first { all -> all.any { it.name == "routine-test.jpg" } }.first { it.name == "routine-test.jpg" } }
    }

    private fun bytes(): ByteArray = app.contentResolver.openInputStream(MediaStore.setRequireOriginal(scan()!!))!!.use { it.readBytes() }
    private fun allowed(item: MediaItem) = runBlocking { routines.access.allowed(listOf(item)).isNotEmpty() }
    private fun texts() = notifications.activeNotifications.map { it.notification.extras.getCharSequence("android.text").toString() }

    private fun wake(job: Int) {
        val answer = shell("cmd jobscheduler run -f ${app.packageName} $job")
        assertTrue(answer, "Running" in answer)
    }

    @Test fun aNightCompressesOnlyWhatTheAppCouldUnlock() {
        val photo = addPhoto()
        app.clock = { Instant.now() + Duration.ofDays(60) }
        routines.turn(Routine.Night, true)
        await("the night to be planned") { "JOB" in shell("dumpsys jobscheduler ${app.packageName}") }
        Thread.sleep(1_000)

        wake(RoutineScheduler.NIGHT)
        await("the pause to be told") { texts().any { "Ouvre Bajou" in it } }
        assertArrayEquals("never allowed", original, bytes())

        // Opening the app is enough: nobody taps anything.
        ActivityScenario.launch(MainActivity::class.java).use { await("the photo to be unlocked") { allowed(photo) } }
        wake(RoutineScheduler.NIGHT)
        await("the night to end") { routines.memory.value.lastNight != null }
        assertEquals(1, routines.memory.value.lastNight!!.compressed)
        assertTrue(bytes().size < original.size * 0.9)
    }

    @Test fun aTapOnTheNotificationCompressesANewPhoto() {
        routines.turn(Routine.RightAfter, true)
        Thread.sleep(2_000) // Android dates files to the second.
        addPhoto()
        wake(RoutineScheduler.FILES)
        await("the offer") { texts().any { "Touche pour alléger" in it } }
        assertArrayEquals("only offered", original, bytes())
        // A real tap: Android ignores an app that opens a screen by itself.
        val device = UiDevice.getInstance(instrumentation)
        device.openNotification()
        checkNotNull(device.wait(Until.findObject(By.textContains("Touche pour alléger")), 20_000)) { "Notification not shown" }.click()
        await("the lighter photo") { app.services.compression.job.state.value?.compressed == 1 }
        assertTrue(bytes().size < original.size * 0.9)
        app.services.compression.job.clear()
    }

    @Test fun theReminderCountsWhatIsLeftToSort() {
        addPhoto()
        routines.turn(Routine.Weekly, true)
        app.sendBroadcast(Intent(app, RoutineReceiver::class.java).setAction(RoutineScheduler.REMIND))
        await("the reminder") { texts().any { "à trier" in it } }
    }

    private companion object {
        const val PHOTO = "/sdcard/DCIM/Camera/routine-test.jpg"
    }
}
