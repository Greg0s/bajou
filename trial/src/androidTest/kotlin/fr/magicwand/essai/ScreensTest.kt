package fr.magicwand.essai

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Rule
import org.junit.Test

/** Parcourt l'application comme une personne, et garde une capture de chaque écran. */
class ScreensTest {
    @get:Rule(order = 0) val permissions = grantMedia()
    @get:Rule(order = 1) val screen = createEmptyComposeRule()

    private fun capture(name: String) {
        val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        screen.waitForIdle()
        val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        File(dir, "$name.png").apply { parentFile?.mkdirs() }.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // Aperçu léger, recopié dans le journal pour être visible sans télécharger les résultats.
        val small = Bitmap.createScaledBitmap(shot.copy(Bitmap.Config.ARGB_8888, false), 400, 400 * shot.height / shot.width, true)
        File(dir, "$name.apercu.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun choisirCompresserComparer() {
        val photo = addMedia("photo.jpg", false)
        ActivityScenario.launch(MainActivity::class.java).use {
            val tile = hasContentDescription(photo.name, substring = true)
            screen.waitUntilAtLeastOneExists(tile, 15_000)
            screen.onNode(tile).performClick()
            Thread.sleep(1500) // miniatures
            capture("1-choix")
            screen.onNodeWithText("Compresser 1 copie", substring = true).performClick()
            screen.waitUntilAtLeastOneExists(hasText("Autre essai"), 60_000)
            screen.onNodeWithText("Conservé : date, lieu, orientation, appareil").assertExists()
            capture("2-resultat")
            screen.onNodeWithText("Comparer les images").performClick()
            screen.waitUntilAtLeastOneExists(hasText("Copie, ", substring = true), 15_000)
            Thread.sleep(2500) // décodage des deux images
            capture("3-comparaison")
            screen.onNodeWithText("Fermer").performClick()
            screen.onNodeWithText("Autre essai").performClick()
            screen.onNodeWithText("Vidéos").performClick()
            screen.onNodeWithText("Sélectionne des fichiers").assertExists()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun reglerALOeil() {
        val photo = addMedia("photo.jpg", false)
        ActivityScenario.launch(MainActivity::class.java).use {
            val tile = hasContentDescription(photo.name, substring = true)
            screen.waitUntilAtLeastOneExists(tile, 15_000)
            screen.onNode(tile).performClick()
            screen.onNodeWithText("Régler la limite à l'œil").performClick()
            screen.waitUntilAtLeastOneExists(hasText("Cette version me convient") and isEnabled(), 30_000)
            screen.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo(0f, 0f..8f, 7)))
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(5f) }
            screen.waitUntilAtLeastOneExists(hasText("Cette version me convient") and isEnabled(), 30_000)
            Thread.sleep(1500)
            capture("4-reglage")
            screen.onNodeWithText("Cette version me convient").performClick()
            screen.waitUntilAtLeastOneExists(hasText("Partager mes choix"), 30_000)
            Thread.sleep(500)
            capture("5-choix")
        }
    }
}
