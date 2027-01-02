package fr.bajou.shrunk

import android.media.MediaScannerConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import fr.bajou.core.testing.Pictures
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app as people install it. Its code is shrunk, which can remove or rename what is only reached by name:
 * the native JPEG encoder, the bundled map and face model, the databases, the saved screens. This test goes through each of them.
 */
@RunWith(AndroidJUnit4::class)
class ReleaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.context
    private val device = UiDevice.getInstance(instrumentation)

    private fun add(folder: String, name: String, bytes: ByteArray) {
        val source = File(context.getExternalFilesDir(null), name).apply { writeBytes(bytes) }
        device.executeShellCommand("mkdir -p /sdcard/$folder")
        device.executeShellCommand("cp $source /sdcard/$folder/$name")
        val indexed = CountDownLatch(1)
        MediaScannerConnection.scanFile(context, arrayOf("/sdcard/$folder/$name"), null) { _, uri -> if (uri != null) indexed.countDown() }
        assertTrue("$name not indexed", indexed.await(20, TimeUnit.SECONDS))
    }

    @Before fun prepare() {
        for (name in listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "ACCESS_MEDIA_LOCATION")) device.executeShellCommand("pm grant $APP android.permission.$name")
        add("DCIM/Camera", "release-test.jpg", context.assets.open("photo.jpg").use { it.readBytes() })
        for (name in Pictures.solo) add("DCIM/Release", "$name.jpg", Pictures.bytes(name))
    }

    @After fun clean() {
        device.executeShellCommand("am force-stop $APP")
        device.executeShellCommand("rm -rf /sdcard/DCIM/Release /sdcard/DCIM/Camera/release-test.jpg")
    }

    /** Like the icon of the app: a task left open comes back as it was. */
    private fun open() {
        val answer = device.executeShellCommand("am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $APP/.MainActivity")
        assertTrue(answer, "Error" !in answer)
    }

    private fun find(what: BySelector): UiObject2 =
        checkNotNull(device.wait(Until.findObject(what), 30_000)) { "$what not found. On screen: ${device.findObjects(By.pkg(APP)).mapNotNull { it.text ?: it.contentDescription }}" }

    private fun see(text: String) = find(By.textContains(text))
    private fun tap(text: String) = see(text).click()

    @Test fun everythingReachedByNameIsStillThere() {
        open()
        // Only asked the first time. The emulator speaks English.
        tap("Get started")
        // Android starts the screens again in the chosen language, at the same page.
        find(By.desc("Settings")).click()
        tap("Language")
        tap("Français")
        see("Réglages")
        see("Mémoire de Bajou")
        device.pressBack()
        // The face model, and the database of the prints.
        tap("Doublons")
        see("Le même visage sur 5 photos")
        device.pressBack()

        // Android closes the app behind the person's back: the same screen comes back.
        tap("Dates et lieux")
        see("Choisir le lieu")
        device.pressHome()
        assertTrue(device.wait(Until.gone(By.pkg(APP).depth(0)), 10_000))
        device.executeShellCommand("am kill $APP")
        open()

        // The map and its towns.
        tap("Choisir le lieu")
        find(By.clazz("android.widget.EditText")).text = "biarritz"
        see("Pyrénées-Atlantiques, France")
        device.executeShellCommand("am force-stop $APP")
        open()

        // The native encoder, the service, and the replacement of a file.
        tap("Alléger")
        tap("Alléger, gagner")
        find(By.res("android:id/button1")).click()
        see("Libérer")
    }

    private companion object { const val APP = "fr.bajou.app" }
}
