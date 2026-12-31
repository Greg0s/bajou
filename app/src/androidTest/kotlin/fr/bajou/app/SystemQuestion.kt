package fr.bajou.app

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

/**
 * Presses a button of Android's own question, then waits for the app to be in front again: until then its screens cannot be searched,
 * and on a slow emulator Compose gives up before they are.
 */
fun UiDevice.answerSystem(button: String) {
    checkNotNull(wait(Until.findObject(By.res("android:id/$button")), 20_000)) { "No system question" }.click()
    val app = InstrumentationRegistry.getInstrumentation().targetContext.packageName
    check(wait(Until.hasObject(By.pkg(app).depth(0)), 20_000)) { "The app did not come back after the system question" }
}
