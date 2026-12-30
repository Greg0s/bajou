package fr.bajou.app

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.rules.ExternalResource

/**
 * Keeps screenshots, with a small copy that CI prints in the job log.
 * They are written once the test is over: Android would list them as new photos to sort.
 */
class Captures : ExternalResource() {
    private val shots = LinkedHashMap<String, Bitmap>()

    fun take(name: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { shots[name] = it.copy(Bitmap.Config.ARGB_8888, false) }
    }

    /** Shows what was on screen when [action] failed. */
    fun <T> onFailure(name: String, action: () -> T): T = try { action() } catch (e: Throwable) { take(name); throw e }

    override fun after() {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File) ?: return
        folder.mkdirs()
        // Otherwise the next test finds these pictures among the photos to sort.
        File(folder, ".nomedia").createNewFile()
        for ((name, shot) in shots) {
            File(folder, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val small = Bitmap.createScaledBitmap(shot, 400, 400 * shot.height / shot.width, true)
            File(folder, "$name.apercu.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }
        }
    }
}
