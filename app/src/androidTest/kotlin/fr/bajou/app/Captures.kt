package fr.bajou.app

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.rules.ExternalResource

fun skipTheMeeting() = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MainApplication).services.memory.meet()

/**
 * Keeps screenshots, with a small copy that CI prints in the job log.
 * Android would list them as new photos to sort: they are written once the test is over, in a folder that it must ignore.
 */
class Captures : ExternalResource() {
    private val shots = LinkedHashMap<String, Bitmap>()

    fun take(name: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { shots[name] = it.copy(Bitmap.Config.ARGB_8888, false) }
    }

    /** Shows what was on screen when [step] failed. */
    fun <T> ifItFails(name: String, step: () -> T): T = try { step() } catch (e: Throwable) { take("$name-failed"); throw e }

    /** The question of the first opening would hide the home screen. */
    override fun before() = skipTheMeeting()

    override fun after() {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File) ?: return
        folder.mkdirs()
        File(folder, ".nomedia").createNewFile()
        for ((name, shot) in shots) {
            File(folder, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val small = Bitmap.createScaledBitmap(shot, 400, 400 * shot.height / shot.width, true)
            File(folder, "$name.apercu.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }
        }
    }
}
