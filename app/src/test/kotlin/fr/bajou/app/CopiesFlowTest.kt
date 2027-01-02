package fr.bajou.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Navigation
import fr.bajou.core.copies.CopyReader
import fr.bajou.core.copies.Fingerprint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.Verdict
import fr.bajou.data.MediaRequests
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** From the tile to the review screen. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class CopiesFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val camera = photo(1, bytes = 5_000_000)
    private val filed = photo(2, bytes = 5_000_000, folder = "Pictures/Vacances/")
    private val other = photo(3, bytes = 4_000_000)
    private val download = photo(4, bytes = 4_000_000, folder = "Download/")
    private val library = FakeMediaLibrary(camera, filed, other, download)
    private val store = FakeDecisionStore()
    private var identical = true
    private val reader = object : CopyReader {
        override suspend fun fingerprints(items: List<MediaItem>) = items.associate { it.key to Fingerprint("${it.sizeBytes}") }
        override suspend fun wholePrints(items: List<MediaItem>) = fingerprints(items)
        override suspend fun identical(a: MediaItem, b: MediaItem) = identical
    }

    private fun start() {
        val requests = object : MediaRequests {
            override fun trash(items: List<MediaItem>) = error("Only the review screen sends files to the trash")
            override fun edit(items: List<MediaItem>) = error("Nothing is edited")
        }
        val services = testServices(library, store, requests, copyReader = reader)
        compose.setContent { AppTheme { Navigation(services, false) {} } }
        waitFor("2 copies")
        compose.onNodeWithText("Doublons").performScrollTo().performClick()
        waitFor("Copies identiques")
    }

    private fun waitFor(text: String) = compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) { waitFor(text); compose.onAllNodes(hasText(text, substring = true)).onFirst().performClick() }

    @Test fun copiesLeaveOnlyThroughTheReview() {
        start()
        waitFor("Jeter 2 copies")
        tap("Vacances")
        tap("Jeter 1 copie")
        waitFor("Mettre 1 élément à la corbeille")
        assertEquals(mapOf(download.key to Verdict.Discard), store.history.value.verdicts)
    }

    @Test fun eachCopySaysWhereItIs() {
        start()
        waitFor("Pictures › Vacances")
        waitFor("DCIM › Camera")
    }

    @Test fun theLastCopyKeptStays() {
        start()
        waitFor("Jeter 2 copies")
        tap("Vacances"); waitFor("Jeter 1 copie")
        tap("Download"); waitFor("Tout garder")
        tap("Tout garder")
        waitFor("Rien en double")
        assertEquals(emptyMap<Any, Any>(), store.history.value.verdicts)
    }

    @Test fun aDifferenceFoundAtTheEndKeepsTheFiles() {
        identical = false
        start()
        tap("Jeter 2 copies")
        waitFor("n’étaient pas identiques")
        assertEquals(emptyMap<Any, Any>(), store.history.value.verdicts)
    }
}
