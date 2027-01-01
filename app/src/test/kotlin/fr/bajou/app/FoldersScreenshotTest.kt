package fr.bajou.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.SortScreen
import fr.bajou.app.ui.SortState
import fr.bajou.app.ui.folders.DeletedFolder
import fr.bajou.app.ui.folders.FolderChips
import fr.bajou.app.ui.folders.FolderScreen
import fr.bajou.app.ui.folders.FolderState
import fr.bajou.app.ui.folders.FoldersScreen
import fr.bajou.app.ui.folders.MoveState
import fr.bajou.core.folders.Folders
import fr.bajou.core.folders.folders
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.Verdict
import java.time.Instant
import java.time.YearMonth
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Compares the folder screens with their reference pictures. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class FoldersScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private var id = 0L
    private fun files(count: Int, folder: String, day: String = "2026-08-12") = List(count) { photo(++id, day, folder = folder) }
    private val whatsApp = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/"
    private val camera = files(34, "DCIM/Camera/")
    private val items = files(41, "Pictures/Famille/") + files(12, "Pictures/Voyages/") + camera + files(81, whatsApp) +
        files(9, "Pictures/Screenshots/", "2026-02-01") + files(3, "Pictures/Screenshots/") + files(2, "Pictures/Twitter/") + files(5, "Download/")
    private val mine = setOf("Pictures/Famille/", "Pictures/Voyages/", "Pictures/Papiers/")
    private fun state(items: List<fr.bajou.core.media.MediaItem> = this.items, mine: Set<String> = this.mine, planned: Int = 0): Folders {
        val plans = camera.take(planned).mapIndexed { i, item -> item.key to if (i % 3 == 0) "Pictures/Voyages/" else "Pictures/Famille/" }.toMap()
        return folders(items, plans.keys.associateWith { Verdict.Keep }, mine, plans, Instant.parse("2026-12-29T12:00:00Z"))
    }

    private fun check(name: String, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalMediaImages provides drawnImages, LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(false) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content) }
            }
        }
        compose.waitForIdle()
        // Text is smoothed slightly differently from one machine to another.
        val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f))
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", options)
    }

    @Composable private fun List(folders: Folders, move: MoveState = MoveState.Idle) = FoldersScreen(folders, move, {}, {}, {}, {})
    @Composable private fun One(state: FolderState) = FolderScreen(state, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})

    @Test fun folders() = check("folders") { List(state()) }
    @Test fun foldersFirstTime() = check("folders-first-time") { List(state(items = camera, mine = emptySet())) }
    @Test fun foldersPlanned() = check("folders-planned") { List(state(planned = 7)) }
    @Test fun foldersLargeText() = check("folders-large-text", fontScale = 2f) { List(state(), MoveState.Done(moved = 5, failed = 1)) }
    @Test fun folder() = check("folder") {
        val folder = state().find(whatsApp)!!
        One(FolderState(whatsApp, folder.items, folder.unsorted, state().mine, folder.items.take(4).map { it.id }.toSet()))
    }
    @Test fun folderOfMine() = check("folder-mine") {
        val folder = state().mine[0]
        One(FolderState(folder.path, folder.items, 0, state().mine, move = MoveState.Moving(12, 41)))
    }
    @Test fun folderDeleting() {
        val folder = state().find(whatsApp)!!
        // Same place as the others, but the picture must show the dialog, which has its own window.
        compose.setContent { CompositionLocalProvider(LocalMediaImages provides drawnImages) { AppTheme(false) { One(FolderState(whatsApp, folder.items, 0, state().mine)) } } }
        compose.onNodeWithText("Supprimer ce dossier").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/folder-deleting.png", RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f)))
    }
    @Test fun folderDeleted() = check("folder-deleted") {
        FoldersScreen(state(items = items.filter { "Famille" !in it.folder }, mine = mine - "Pictures/Famille/"), MoveState.Idle, {}, {}, {}, {}, DeletedFolder("Famille", 41))
    }
    @Test fun sortWithFolders() = check("sort-with-folders") {
        SortScreen(
            LotId.Month(YearMonth.of(2026, 8)), SortState.Sorting(camera[2], left = 22, total = 24, canUndo = true), noSorting, {}, {},
            whileSorting = listOf { _, _ -> FolderChips(state().mine, {}, {}) },
        )
    }
}
