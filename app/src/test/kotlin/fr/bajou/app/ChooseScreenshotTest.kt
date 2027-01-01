package fr.bajou.app

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.choose.ChooseScreen
import fr.bajou.app.ui.choose.ChooseState
import fr.bajou.app.ui.choose.Pick
import fr.bajou.core.choose.Person
import fr.bajou.core.choose.Series
import fr.bajou.core.choose.people
import fr.bajou.core.testing.Pictures
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.Cheeks
import fr.bajou.core.triage.RoomState
import fr.bajou.data.DevicePhotoReader
import fr.bajou.data.PrintStore
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The drawings go through the real face detection, so these pictures also show whether it works. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class ChooseScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun choosing(drawn: DrawnSeries, kept: Set<Int>, shown: Int = 0): ChooseState.Choosing {
        val reader = DevicePhotoReader(picturesOf(drawn), PrintStore(ApplicationProvider.getApplicationContext<Context>(), name = null))
        return choosing(drawn, kept, shown, runBlocking { people(drawn.photos.map { reader.faces(it) }) })
    }

    private fun choosing(drawn: DrawnSeries, kept: Set<Int>, shown: Int, people: List<Person>?) = ChooseState.Choosing(
        Pick(Series(drawn.photos), kept.mapTo(HashSet()) { drawn.photos[it].key }, shown, touched = kept.isNotEmpty()), people, 8, 64, canUndo = true,
    )

    private fun check(name: String, state: ChooseState, drawn: DrawnSeries? = null, fontScale: Float = 1f, before: () -> Unit = {}) {
        compose.setContent {
            CompositionLocalProvider(
                LocalMediaImages provides picturesOf(*listOfNotNull(drawn).toTypedArray()), LocalDensity provides Density(LocalDensity.current.density, fontScale),
            ) { AppTheme(false) { ChooseScreen(state, {}, {}, {}, {}, {}, {}) } }
        }
        compose.waitForIdle()
        before()
        compose.waitForIdle()
        val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f))
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", options)
    }

    private val solo = DrawnSeries(1, "2026-08-12", Pictures.solo)
    private val family = DrawnSeries(1, "2026-08-12", Pictures.family)
    private val group = DrawnSeries(1, "2026-08-12", Pictures.group)

    @Test fun oneFace() = check("choose-one-face", choosing(solo, setOf(0, 4)), solo)
    @Test fun oneFaceUntouched() = check("choose-one-face-untouched", choosing(solo, emptySet()), solo)
    @Test fun enlarged() = check("choose-enlarged", choosing(solo, setOf(0), shown = 1), solo) { compose.onNodeWithContentDescription("Photo 2 en entier").performClick() }
    @Test fun family() = check("choose-family", choosing(family, setOf(0, 2), shown = 2), family)
    @Test fun familyLargeText() = check("choose-family-large-text", choosing(family, setOf(2), shown = 2), family, fontScale = 2f)
    @Test fun group() = check("choose-group", choosing(group, setOf(1, 3), shown = 3), group)
    @Test fun groupUnfolded() = check("choose-group-unfolded", choosing(group, setOf(1, 3), shown = 3), group) {
        compose.onNodeWithText("Voir les", substring = true).performScrollTo().performClick()
    }
    @Test fun noFace() {
        val hills = DrawnSeries(20, "2026-08-12", emptyList())
        val photos = List(3) { photo(20L + it) }
        check("choose-no-face", ChooseState.Choosing(Pick(Series(photos), setOf(photos[1].key), 1, true), emptyList(), 2, 9, canUndo = false), hills)
    }
    @Test fun comparing() = check("choose-comparing", choosing(solo, emptySet(), 0, people = null), solo)
    private val room = RoomState(books = 5, boxes = 2, arrivals = 0, lit = false, Cheeks.Half)
    @Test fun finished() = check("choose-finished", ChooseState.Finished(kept = 12, discarded = 23, later = 1, canUndo = true, room))
    @Test fun nothing() = check("choose-nothing", ChooseState.Finished(kept = 0, discarded = 0, later = 0, canUndo = false, room))
}
