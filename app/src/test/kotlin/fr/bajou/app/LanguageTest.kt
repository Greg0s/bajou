package fr.bajou.app

import android.app.NotificationManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.routines.DeviceNotices
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.app.ui.formatSize
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import fr.bajou.data.MediaRequests
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Android itself changes the language since version 13. On Android 12 the app does, hence the two versions tried here. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LanguageTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Context>()

    /** Kept outside of the activity: the next test must not start with it. */
    @After fun forget() { LanguageChoice(app).value = Language.Phone }

    private fun waitFor(text: String) = compose.waitUntil("\"$text\" on screen", PATIENCE) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun opensWith(text: String, size: String) = ActivityScenario.launch(MainActivity::class.java).use {
        waitFor(text)
        assertEquals(size, formatSize(2_500_000).replace('\u00A0', ' '))
        assertEquals("notifications too", text, app.inAppLanguage().getString(R.string.welcome_allow))
    }

    @Test @Config(sdk = [32, 36], qualifiers = "fr-rFR") fun speaksFrenchOnAFrenchPhone() = opensWith(FRENCH, "2,5 Mo")
    @Test @Config(sdk = [32, 36], qualifiers = "en-rGB") fun speaksEnglishOnAnEnglishPhone() = opensWith(ENGLISH, "2.5 MB")
    @Test @Config(sdk = [32, 36], qualifiers = "es-rES") fun speaksEnglishWhenThePhoneUsesAnotherLanguage() = opensWith(ENGLISH, "2.5 MB")

    @Test @Config(sdk = [32], qualifiers = "es-rES") fun theChoiceWinsOverThePhone() {
        LanguageChoice(app).value = Language.French
        opensWith(FRENCH, "2,5 Mo")
        LanguageChoice(app).value = Language.Phone
        opensWith(ENGLISH, "2.5 MB")
    }

    /** With every screen closed, Android gives the app the language of the phone again. Routines often notify at that moment. */
    @Test @Config(sdk = [32, 36], qualifiers = "en-rUS") fun aNotificationWithoutAnyScreenKeepsTheChoice() {
        LanguageChoice(app).value = Language.French
        assertEquals("the phone", "en", app.resources.configuration.locales[0].language)
        DeviceNotices(app).freshFiles(1_200, 2_500_000)
        val shown = app.getSystemService(NotificationManager::class.java).activeNotifications.single().notification
        assertEquals("1 200 fichiers, 2,5 Mo à gagner. Touche pour alléger.", shown.extras.getCharSequence("android.text").toString().replace(Regex("[\u00A0\u202F]"), " "))
    }

    @Test @Config(sdk = [32, 36], qualifiers = "fr-w412dp-h915dp-420dpi") fun isPickedInTheSettings() {
        val noRequest = object : MediaRequests {
            override fun trash(items: List<MediaItem>) = error("Nothing to discard here")
            override fun edit(items: List<MediaItem>) = error("Nothing to change here")
        }
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { AppTheme { Navigation(testServices(FakeMediaLibrary(photo(1)), FakeDecisionStore(), noRequest), false) {} } } }
            compose.waitUntil(PATIENCE) { compose.onAllNodes(hasContentDescription("Réglages")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Réglages").performClick()
            waitFor("Langue")
            compose.onNodeWithText("Langue").performScrollTo().performClick()
            waitFor("English")
            compose.onNodeWithText("English").performClick()
            compose.waitUntil(PATIENCE) { LanguageChoice(app).value == Language.English }
        }
    }

    private companion object {
        const val FRENCH = "Autoriser l’accès aux photos"
        const val ENGLISH = "Allow access to photos"
    }
}
