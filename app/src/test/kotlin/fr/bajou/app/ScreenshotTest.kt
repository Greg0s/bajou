package fr.bajou.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.FeatureTile
import fr.bajou.app.ui.HomeScreen
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.ReviewScreen
import fr.bajou.app.ui.ReviewState
import fr.bajou.app.ui.SortScreen
import fr.bajou.app.ui.SortState
import fr.bajou.app.ui.WelcomeScreen
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.TriageHistory
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.overview
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Compares each screen with its reference picture in `src/test/screenshots`.
 * After a wanted change: `./gradlew :app:recordRoborazziDebug`, then look at every changed picture.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val library = List(24) { photo(it + 1L, "2026-08-%02d".format(it + 1)) } +
        List(9) { photo(it + 100L, "2026-06-10") } +
        List(5) { photo(it + 200L, "2026-07-02", 900_000, "Pictures/Screenshots/") } +
        List(3) { video(it + 300L, bytes = 480_000_000L * (it + 1)) }

    private fun check(name: String, dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalMediaImages provides drawnImages, LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content) }
            }
        }
        compose.waitForIdle()
        // Text is smoothed slightly differently from one machine to another.
        val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f))
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", options)
    }

    @Composable private fun Home(history: TriageHistory = TriageHistory(), partial: Boolean = false, empty: Boolean = false, tiles: List<FeatureTile> = emptyList()) =
        HomeScreen(overview(if (empty) emptyList() else library, history, ZoneOffset.UTC), partial, tiles, {}, {}, {})

    private val sorting = SortState.Sorting(library[2], position = 3, total = 24, canUndo = true)
    @Composable private fun Sort(state: SortState = sorting) = SortScreen(LotId.Month(YearMonth.of(2026, 8)), state, { _, _ -> }, {}, {}, {})

    private val someDiscarded = TriageHistory(library.take(4).associate { it.key to Verdict.Discard }, setOf(YearMonth.of(2026, 5)))

    @Test fun welcomeRefused() = check("welcome-refused") { WelcomeScreen(refused = true, {}, {}) }
    @Test fun home() = check("home") { Home(someDiscarded, partial = true) }
    @Test fun homeFresh() = check("home-fresh") { Home(TriageHistory(library.drop(3).associate { it.key to Verdict.Keep }, setOf(YearMonth.of(2026, 7)))) }
    @Test fun homeWithFeatures() = check("home-with-features") {
        // Stand-ins: each feature brings its own label and icon.
        val counts = listOf(11_600_000_000 to "11,6 Go à gagner", 0L to "Rien en double", null to null)
        Home(tiles = counts.map { (left, detail) -> FeatureTile(R.string.app_name, R.drawable.ic_back, left, detail) {} })
    }
    @Test fun homeLargeText() = check("home-large-text", fontScale = 2f) { Home(someDiscarded) }
    @Test fun homeAllSorted() = check("home-all-sorted") { Home(TriageHistory(library.associate { it.key to Verdict.Keep }, setOf(YearMonth.of(2026, 8)))) }
    @Test fun sort() = check("sort") { Sort() }
    @Test fun sortVideoLargeText() = check("sort-video-large-text", fontScale = 2f) { Sort(sorting.copy(item = library.last())) }
    @Test fun sortFinished() = check("sort-finished") { Sort(SortState.Finished(keptIds = List(20) { it.toLong() }, discarded = 4, canUndo = true)) }
    @Test fun review() = check("review") {
        ReviewScreen(ReviewState(library.take(8).mapIndexed { i, item -> ReviewState.Row(item, discard = i != 1) }), {}, {}, {})
    }
    @Test fun reviewDark() = check("review-dark", dark = true) {
        ReviewScreen(ReviewState(library.take(8).map { ReviewState.Row(it, discard = true) }), {}, {}, {})
    }
    @Test fun reviewDone() = check("review-done") { ReviewScreen(ReviewState(emptyList(), trashed = 7), {}, {}, {}) }
}
