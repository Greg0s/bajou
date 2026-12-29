package fr.magicwand.app

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Keeps a screenshot, and a small copy that CI prints in the job log. */
fun capture(name: String) {
    val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
    val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false) ?: return
    File(folder).mkdirs()
    File(folder, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val small = Bitmap.createScaledBitmap(shot, 400, 400 * shot.height / shot.width, true)
    File(folder, "$name.apercu.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }
}
