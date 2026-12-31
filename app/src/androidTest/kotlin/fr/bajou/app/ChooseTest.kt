package fr.bajou.app

import android.Manifest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import fr.bajou.core.testing.Pictures
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Near-identical photos on a real Android: real thumbnails, real decoder, and the face model read from the installed app. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ChooseTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    @get:Rule(order = 0) val captures = Captures()
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    private fun addPhotos(names: List<String>) { for (name in names) SharedStorage.addPhoto(FOLDER, "$name.jpg", Pictures.bytes(name)) }

    /** The other tests count the photos of the phone. */
    @After fun removePhotos() = SharedStorage.deleteFolders(FOLDER)

    private fun waitFor(text: String) = captures.ifItFails("choose") { screen.waitUntilAtLeastOneExists(hasText(text, substring = true), 30_000) }
    private fun tap(text: String) { waitFor(text); screen.onNodeWithText(text, substring = true).performClick() }

    @Test fun choosesAmongFacesAndGroups() {
        addPhotos(Pictures.solo)
        addPhotos(Pictures.family)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Doublons")
            screen.onNodeWithText("Doublons").performScrollTo().performClick()
            // Both series were added within a few seconds: either can come first.
            repeat(2) {
                screen.waitUntilAtLeastOneExists(hasContentDescription("Photo 1"), 30_000)
                val alone = screen.onAllNodes(hasText("Le même visage sur 5 photos", substring = true)).fetchSemanticsNodes().isNotEmpty()
                if (!alone) waitFor("Une ligne par personne")
                screen.onNodeWithContentDescription("Photo 1").performClick()
                waitFor("Garder 1")
                Thread.sleep(2_000) // Lets the close-ups appear, for the picture only.
                captures.take(if (alone) "choose-1-one-face" else "choose-2-family")
                tap(if (alone) "Garder 1, jeter 4" else "Garder 1, jeter 3")
            }
        }
    }

    private companion object {
        const val FOLDER = "DCIM/Choose/"
    }
}
