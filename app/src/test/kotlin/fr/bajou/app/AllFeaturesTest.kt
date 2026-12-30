package fr.bajou.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.app.ui.features
import fr.bajou.core.folders.FileMover
import fr.bajou.core.folders.Move
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeCompressionStore
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeWallStore
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The features were built apart: these tests check what happens where they meet. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class AllFeaturesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val library = FakeMediaLibrary(photo(1), photo(2), photo(3, "2026-07-02"), video(4))
    private val noRequest = object : MediaRequests {
        override fun trash(items: List<MediaItem>) = error("Nothing to discard here")
        override fun edit(items: List<MediaItem>) = error("Nothing to change here")
    }
    private fun waitFor(text: String) = compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun everyTileOpensAndComesBackHome() {
        val services = testServices(library, FakeDecisionStore(), noRequest)
        compose.setContent { AppTheme { Navigation(services, false) {} } }
        val tiles = listOf(R.string.lots_title) + features(services).map { it.label }
        assertEquals(6, tiles.size)
        for (tile in tiles.map(compose.activity::getString)) {
            waitFor("Trier les vidéos lourdes"); waitFor(tile)
            compose.onNodeWithText(tile).performScrollTo().performClick()
            compose.waitUntil("back button after $tile", PATIENCE) { compose.onAllNodes(hasContentDescription("Retour")).fetchSemanticsNodes().size == 1 }
            compose.onNodeWithContentDescription("Retour").performClick()
        }
        waitFor("Trier les vidéos lourdes")
    }

    /** Files taken out of another app's folder get a new id. */
    @Test fun aPhotoThatChangesIdKeepsItsFrameAndIsNotCompressedAgain() = runBlocking {
        val hung = library.items.value.first()
        val walls = FakeWallStore()
        val compressed = FakeCompressionStore()
        val mover = FileMover { item, folder -> item.copy(id = item.id + 100, folder = folder).also { library.replace(item, it) } }
        val services = testServices(library, FakeDecisionStore(), noRequest, compressed, walls = walls, mover = mover)
        services.wall.hang(hung, 0)
        compressed.markHandled(hung.key)
        assertEquals(1, services.filing.move(listOf(Move(hung, "Pictures/Famille/"))))
        val moved = library.items.value.first { it.id == 101L }
        assertEquals(listOf(moved), services.wall.photos.first())
        assertTrue(moved.key in compressed.handled.first())
    }
}
