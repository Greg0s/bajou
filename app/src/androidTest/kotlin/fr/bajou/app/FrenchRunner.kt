package fr.bajou.app

import android.app.LocaleManager
import android.os.LocaleList
import android.os.SystemClock
import androidx.test.runner.AndroidJUnitRunner

/** The emulator speaks English and these tests look for French texts. `ReleaseTest` starts in English and changes the language like a person. */
class FrenchRunner : AndroidJUnitRunner() {
    override fun onStart() {
        targetContext.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags("fr")
        val limit = SystemClock.uptimeMillis() + 10_000
        while (targetContext.applicationContext.resources.configuration.locales[0].language != "fr") {
            check(SystemClock.uptimeMillis() < limit) { "The app did not switch to French" }
            SystemClock.sleep(50)
        }
        super.onStart()
    }
}
