package fr.bajou.app.dates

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
import fr.bajou.app.drawnImages
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.dates.Atlas
import fr.bajou.app.ui.dates.ChooseFilesScreen
import fr.bajou.app.ui.dates.DatesActions
import fr.bajou.app.ui.dates.DatesScreen
import fr.bajou.app.ui.dates.DatesState
import fr.bajou.app.ui.dates.Draft
import fr.bajou.app.ui.dates.LocalMapWork
import fr.bajou.app.ui.dates.PlacePicker
import fr.bajou.app.ui.dates.filesByMonth
import fr.bajou.core.details.Change
import fr.bajou.core.details.PlaceGap
import fr.bajou.core.details.SkipReason
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.map.Places
import fr.bajou.core.map.WorldMap
import fr.bajou.core.testing.photo
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class DatesScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val biarritz = GeoPoint(43.4806, -1.5569)
    private val files = List(31) { photo(it + 1L, if (it < 20) "2026-08-14" else "2026-08-15") }
    private val dots = listOf(biarritz, GeoPoint(43.66, -1.44), GeoPoint(43.39, -1.66), GeoPoint(43.32, -1.98))
    private val gap = Draft(files, gap = PlaceGap(files, biarritz, 12), place = Change.To(biarritz))
    private val withOthers = DatesActions(onOthers = {})

    private fun check(name: String, fontScale: Float = 1f, before: () -> Unit = {}, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(
                LocalMediaImages provides drawnImages, LocalMapWork provides Dispatchers.Unconfined, LocalDensity provides Density(LocalDensity.current.density, fontScale),
            ) { AppTheme(false) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content) } }
        }
        before()
        compose.waitForIdle()
        val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f))
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", options)
    }

    @Test fun suggestion() = check("dates-suggestion") { DatesScreen(DatesState.Editing(gap), atlas, dots, withOthers) }
    @Test fun suggestionLargeText() = check("dates-suggestion-large-text", fontScale = 2f) { DatesScreen(DatesState.Editing(gap), atlas, dots, withOthers) }
    @Test fun noSuggestion() = check("dates-no-suggestion") {
        DatesScreen(DatesState.Editing(Draft(files, gap = PlaceGap(files, null, 0))), atlas, dots, withOthers)
    }
    @Test fun someLeftWithoutAPlace() = check("dates-never-some", before = { compose.onNodeWithText("Photo par photo").performClick() }) {
        val few = files.take(5)
        DatesScreen(DatesState.Editing(Draft(few, few.take(2), PlaceGap(few, biarritz, 12), place = Change.To(biarritz))), atlas, dots, withOthers)
    }
    @Test fun dropped() = check("dates-dropped") { DatesScreen(DatesState.Editing(gap, dropped = 4), atlas, dots, withOthers) }
    @Test fun nothingLeft() = check("dates-nothing-left") { DatesScreen(DatesState.NothingLeft(false, placeless = 12), atlas, dots, withOthers) }
    @Test fun chosenByHand() = check("dates-chosen") {
        DatesScreen(DatesState.Editing(Draft(files.take(3), places = files.take(3).associate { it.key to biarritz })), atlas, dots, DatesActions())
    }
    @Test fun done() = check("dates-done") { DatesScreen(DatesState.Done(28, mapOf(SkipReason.Unsupported to 3), true), atlas, dots, withOthers) }
    @Test fun picker() = check("dates-picker") { PlacePicker(gap.copy(places = files.associate { it.key to biarritz }), atlas, dots, {}, {}) }
    @Test fun pickerWorld() = check("dates-picker-france") { PlacePicker(Draft(files), atlas, dots, {}, {}) }
    @Test fun search() = check("dates-search") { PlacePicker(gap, atlas, dots, {}, {}, search = "saint-jean") }
    @Test fun chooseFiles() = check("dates-files") { ChooseFilesScreen(filesByMonth(files.take(5) + photo(90, "2026-07-02")), {}, {}) }

    private companion object { val atlas = Atlas(WorldMap.bundled(), Places.bundled()) }
}
