package fr.bajou.app

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.app.ui.about.Work
import fr.bajou.app.ui.about.paragraphs
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import fr.bajou.data.MediaRequests
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class AboutFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val noRequest = object : MediaRequests {
        override fun trash(items: List<MediaItem>) = error("Nothing to discard here")
        override fun edit(items: List<MediaItem>) = error("Nothing to change here")
    }

    private fun open() {
        compose.setContent { AppTheme { Navigation(testServices(FakeMediaLibrary(photo(1)), FakeDecisionStore(), noRequest), false) {} } }
        compose.waitUntil(PATIENCE) { compose.onAllNodes(hasContentDescription("Réglages")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Tes photos restent chez toi")
    }

    private fun waitFor(text: String) = compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun thePrivacyPageGivesTheAddress() {
        open()
        compose.onNodeWithText("Confidentialité").performScrollTo().performClick()
        waitFor("En bref")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("mintymoon.app@gmail.com", substring = true))
    }

    @Test fun eachLicenseOpensInFull() {
        open()
        compose.onNodeWithText("Licences").performScrollTo().performClick()
        waitFor("mozjpeg")
        compose.onNodeWithText("mozjpeg").performClick()
        waitFor("The Independent JPEG Group's JPEG software")
    }

    @Test fun writingOpensTheMailAppWithoutSendingAnything() {
        open()
        compose.onNodeWithText("Nous écrire").performScrollTo().performClick()
        compose.waitForIdle()
        val sent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, sent.action)
        assertEquals("mailto:mintymoon.app@gmail.com", sent.dataString!!.replace("%40", "@"))
        assertNull(sent.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test fun withoutAMailAppTheAddressIsShown() {
        open()
        shadowOf(compose.activity.application).checkActivities(true)
        compose.onNodeWithText("Nous écrire").performScrollTo().performClick()
        waitFor("Écris à mintymoon.app@gmail.com")
    }

    /** Most licenses ask for their text to come with the app: a new file must be shown, and a shown one must exist. */
    @Test fun everyLicenseKeptInTheRepositoryIsShown() {
        assertEquals(File("../third_party/licenses").list()!!.toSet(), Work.entries.map { it.file }.toSet())
        for (work in Work.entries) assert(work.license(compose.activity).length > 100)
    }

    @Test fun paragraphsKeepEveryWordAndTheLists() {
        assertEquals(listOf("a b", "c:\n- d e\n- f\n1. g"), paragraphs("a\nb\n\nc:\n- d\n  e\n- f\n1. g\n"))
        for (work in Work.entries) work.license(compose.activity).let { text ->
            val words = Regex("\\s+")
            assertEquals(text.trim().split(words), paragraphs(text).joinToString("\n\n").split(words))
        }
    }
}
