package fr.bajou.app

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.FeatureTile
import fr.bajou.app.ui.FrameActions
import fr.bajou.app.ui.FramePick
import fr.bajou.app.ui.HomeScreen
import fr.bajou.app.ui.HomeState
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.LotsScreen
import fr.bajou.app.ui.NextStep
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.ReviewScreen
import fr.bajou.app.ui.ReviewState
import fr.bajou.app.ui.SortScreen
import fr.bajou.app.ui.SortState
import fr.bajou.app.ui.VideoBar
import fr.bajou.app.ui.WelcomeScreen
import fr.bajou.app.ui.compress.ChoiceState
import fr.bajou.app.ui.compress.CompressScreen
import fr.bajou.app.ui.compress.EffectScreen
import fr.bajou.app.ui.compress.EffectState
import fr.bajou.app.ui.compress.Freed
import fr.bajou.app.ui.compress.FreedScreen
import fr.bajou.app.ui.compress.PickScreen
import fr.bajou.app.ui.compress.PresetChoice
import fr.bajou.app.ui.compress.OutputScreen
import fr.bajou.app.ui.compress.OutputState
import fr.bajou.app.ui.compress.ProScreen
import fr.bajou.app.ui.compress.ResultScreen
import fr.bajou.app.ui.compress.Samples
import fr.bajou.app.ui.compress.WorkingScreen
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.about.SettingsScreen
import fr.bajou.app.ui.about.LicenseScreen
import fr.bajou.app.ui.about.LicensesScreen
import fr.bajou.app.ui.about.PrivacyScreen
import fr.bajou.app.ui.about.Work
import fr.bajou.app.ui.memory.MeetingScreen
import fr.bajou.app.ui.memory.MemoryScreen
import fr.bajou.app.ui.memory.MemoryState
import fr.bajou.app.ui.memory.RememberedScreen
import fr.bajou.core.backup.Remembered
import fr.bajou.core.compress.CompressionProgress
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.ExpectedLoss
import fr.bajou.core.compress.Metadata
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.folders.Folder
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.Preset
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.VideoCodec
import fr.bajou.core.compress.VideoGoal
import fr.bajou.core.compress.VideoSettings
import fr.bajou.core.compress.lightenings
import fr.bajou.core.compress.plan
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.core.media.StorageSpace
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.RoomState
import fr.bajou.core.triage.TriageHistory
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.overview
import java.time.Duration
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun check(name: String, dark: Boolean = false, fontScale: Float = 1f, before: () -> Unit = {}, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalMediaImages provides drawnImages, LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content) }
            }
        }
        compose.waitForIdle()
        before()
        // Text is smoothed slightly differently from one machine to another.
        val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f))
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", options)
    }

    /** As many tiles as the app will have, with the longest texts. */
    @Composable private fun features() = listOf(
        FeatureTile(R.string.compress, R.drawable.ic_shrink, 11_600_000_000, stringResource(R.string.compress_tile_gain, formatSize(11_600_000_000))) {},
        FeatureTile(R.string.choose_tile, R.drawable.ic_choose, 14L, plural(R.plurals.copies_tile, 214)) {},
        FeatureTile(R.string.dates_title, R.drawable.ic_place, null, null) {},
        FeatureTile(R.string.folders_title, R.drawable.ic_folder, 128L, plural(R.plurals.folders_left, 128)) {},
        FeatureTile(R.string.routines, R.drawable.ic_clock, 1L, stringResource(R.string.routines_tile_none)) {},
    )

    @Composable private fun Home(history: TriageHistory, wall: List<MediaItem> = emptyList(), partial: Boolean = false, emptyFrame: Boolean = false, pick: FramePick? = null) = HomeScreen(
        HomeState(overview(library, history, ZoneOffset.UTC), wall, StorageSpace(118_000_000_000, 128_000_000_000), emptyFrame, pick), partial, features(), {}, {}, {}, {}, noAction, {},
    )
    private val noAction = object : FrameActions {
        override fun open(frame: Int) {}
        override fun close() {}
        override fun hang(item: MediaItem) {}
        override fun takeDown(item: MediaItem) {}
    }

    private fun months(vararg months: Int) = months.mapTo(HashSet()) { YearMonth.of(2026, it) }
    private fun kept(items: List<MediaItem>) = items.associate { it.key to Verdict.Keep }
    private fun room(history: TriageHistory) = overview(library, history, ZoneOffset.UTC).room
    private val before = room(TriageHistory(kept(library.drop(24)), months(5, 6, 7)))
    private val after = room(TriageHistory(kept(library), months(5, 6, 7, 8)))

    private val sorting = SortState.Sorting(library[2], left = 22, total = 24, canUndo = true)
    @Composable private fun Sort(state: SortState = sorting) = SortScreen(
        LotId.Month(YearMonth.of(2026, 8)), state, noSorting, {}, {},
        next = listOf(NextStep(R.string.compress_kept_files, R.drawable.ic_shrink) {}, NextStep(R.string.after_sorting_file, R.drawable.ic_folder) {}),
    )

    @Composable private fun Review(rows: List<ReviewState.Row>, trashed: Int = 0) =
        ReviewScreen(ReviewState(rows, trashed, trashed * 4_000_000L, after, library.take(1)), {}, {}, {})

    private val someDiscarded = TriageHistory(library.take(4).associate { it.key to Verdict.Discard }, setOf(YearMonth.of(2026, 5)))

    @Test fun welcomeRefused() = check("welcome-refused") { WelcomeScreen(refused = true, {}, {}) }
    @Test fun home() = check("home") { Home(TriageHistory(), partial = true) }
    @Test @Config(qualifiers = "fr-w360dp-h740dp-420dpi")
    fun theNextActionNeverNeedsScrolling() {
        compose.setContent { AppTheme(false) { Home(someDiscarded, partial = true) } }
        compose.onNodeWithText("Trier les vidéos lourdes").assertIsDisplayed()
        compose.onNodeWithText("Vérifier 4 éléments à jeter").assertIsDisplayed()
    }
    /** The panel once ended below the screen of a real phone, because of its system bars. */
    @Test @Config(qualifiers = "fr-w411dp-h923dp-420dpi")
    fun homeFitsBetweenTheSystemBars() = fitsBetweenTheSystemBars("home-system-bars", someDiscarded)
    @Test @Config(qualifiers = "fr-w411dp-h923dp-420dpi")
    fun homeInTheEveningFitsBetweenTheSystemBars() =
        fitsBetweenTheSystemBars("home-evening-system-bars", TriageHistory(kept(library.drop(6)) + library.subList(3, 6).associate { it.key to Verdict.Discard }, months(1, 2, 3, 4, 5, 6, 7, 8)))
    /** English words have other lengths: the page with the least room to spare, and the one with the most settings. */
    @Test @Config(qualifiers = "en-rUS-w411dp-h923dp-420dpi")
    fun homeInEnglishFitsBetweenTheSystemBars() = fitsBetweenTheSystemBars("home-english", someDiscarded)
    @Test @Config(qualifiers = "en-rUS-w412dp-h915dp-420dpi")
    fun compressInEnglish() = check("compress-english") { Compress(mine) }
    private fun fitsBetweenTheSystemBars(name: String, history: TriageHistory) {
        lateinit var view: View
        val bars = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 150, 0, 63)).build()
        check(name, before = {
            compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view.rootView, bars) }
            compose.waitForIdle()
            val scroll = compose.onNode(hasScrollAction()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            assertEquals("nothing left to scroll to", 0f, scroll.maxValue(), 0f)
        }) { view = LocalView.current; Home(history, library.take(2)) }
    }
    /** Too small for everything: the panel moves over the room, and never stays halfway. */
    @Test @Config(qualifiers = "fr-w360dp-h740dp-420dpi")
    fun thePanelSettlesAtOneEnd() {
        compose.setContent { AppTheme(false) { Home(someDiscarded, partial = true) } }
        val scroll = { compose.waitForIdle(); compose.onNode(hasScrollAction()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange] }
        fun drag(share: Float) = scroll().maxValue().let { max ->
            compose.onRoot().performTouchInput {
                val slop = viewConfiguration.touchSlop
                down(center); moveBy(Offset(0f, -slop)); repeat(10) { moveBy(Offset(0f, -max * share / 10), 40) }; advanceEventTime(300); up()
            }
        }
        assertTrue("this screen has to scroll", scroll().maxValue() > 0)
        drag(0.3f)
        assertEquals(0f, scroll().value(), 0f)
        drag(0.8f)
        assertEquals(scroll().maxValue(), scroll().value(), 0f)
    }
    @Test fun homeHalfway() = check("home-halfway") { Home(someDiscarded.copy(sortedMonths = months(3, 4, 5)), library.take(1)) }
    @Test fun homeFresh() = check("home-fresh") { Home(TriageHistory(kept(library.drop(3)), months(1, 2, 3, 4, 5, 6, 7, 8)), library.take(3)) }
    @Test fun homeLargeText() = check("home-large-text", fontScale = 2f) { Home(someDiscarded) }
    @Test fun homeAllSorted() = check("home-all-sorted") { Home(TriageHistory(kept(library), months(*IntArray(8) { it + 1 })), library.take(3)) }
    @Test fun lots() = check("lots") { LotsScreen(overview(library, someDiscarded, ZoneOffset.UTC), {}, {}, {}) }
    private val allSorted = TriageHistory(kept(library), months(*IntArray(8) { it + 1 }))
    @Test fun frameTouched() = check("frame-touched", before = {
        compose.onNodeWithContentDescription("Photo du 2 août 2026, au mur").performClick()
        compose.mainClock.advanceTimeBy(500)
    }) { Home(allSorted, library.take(2), emptyFrame = true) }
    @Test fun frameChoices() = check("frame-choices") { Home(allSorted, library.take(2), emptyFrame = true, pick = FramePick(1, false, listOf(library[1]) + library.subList(2, 14))) }
    @Test fun frameChoicesLargeText() = check("frame-choices-large-text", fontScale = 2f) { Home(allSorted, library.take(2), emptyFrame = true, pick = FramePick(2, true, library.subList(2, 14))) }
    @Test fun sort() = check("sort") { Sort() }
    /** The next photo is already there while the first one leaves. */
    @Test fun sortLeaving() = check("sort-leaving", before = {
        compose.onRoot().performTouchInput { down(center); moveBy(Offset(width * 0.2f, 0f)); moveBy(Offset(width * 0.25f, 0f)) }
        compose.waitForIdle()
    }) { Sort(sorting.copy(upcoming = library.subList(3, 5))) }
    @Test fun sortVideoLargeText() = check("sort-video-large-text", fontScale = 2f) { Sort(sorting.copy(item = library.last())) }
    @Test fun sortFinished() = check("sort-finished") { Sort(SortState.Finished(List(20) { it.toLong() }, discarded = 4, canUndo = true, before, after, library.take(1))) }
    private val month = List(60) { if (it % 7 == 2) video(it + 1L, "2026-08-10", 20_000_000).copy(duration = Duration.ofSeconds(12L * it)) else photo(it + 1L, "2026-08-10") }
    private fun marked(vararg at: Int) = at.mapTo(HashSet()) { month[it].key }
    @Test fun sortGrid() = check("sort-grid") { Sort(SortState.Grid(month, emptySet(), month)) }
    @Test fun sortGridSeen() = check("sort-grid-seen", before = { compose.onNode(hasScrollAction()).performScrollToIndex(59); compose.waitForIdle() }) {
        Sort(SortState.Grid(month, marked(1, 46, 51), month))
    }
    @Test fun sortGridLargeText() = check("sort-grid-large-text", fontScale = 2f) { Sort(SortState.Grid(month.take(5), marked(1, 2), month.take(5))) }
    @Test fun sortEnlarged() = check("sort-enlarged", before = {
        compose.onNodeWithContentDescription("Photo du 10 août 2026").performTouchInput { longClick() }
        compose.waitForIdle()
    }) { Sort(SortState.Grid(month.take(1), emptySet(), month.take(1))) }
    @Test fun videoPlaying() = check("video-bar") {
        EveningTheme { Box(Modifier.fillMaxSize().background(Palette.Wall), Alignment.BottomCenter) { VideoBar(true, 14_000, 42_000, false, Modifier.padding(16.dp), {}, {}, {}) } }
    }
    @Test fun review() = check("review") {
        Review(library.take(8).mapIndexed { i, item -> ReviewState.Row(item, discard = i != 1) })
    }
    @Test fun reviewDark() = check("review-dark", dark = true) {
        Review(library.take(8).map { ReviewState.Row(it, discard = true) })
    }
    @Test fun reviewDone() = check("review-done") { Review(emptyList(), trashed = 7) }

    private val mine = Preset(1, "Archives famille", CompressionSettings(PhotoSettings(maxMegapixels = 12, metadata = Metadata.NoPlace), VideoSettings(VideoGoal.Weight(50_000_000), 1080, codec = VideoCodec.Hevc)))
    private val films = List(3) { video(it + 300L, bytes = 480_000_000L * (it + 1)).copy(width = 3840, height = 2160, duration = Duration.ofSeconds(60L * (it + 1))) }

    private val offered = lightenings(library + films.map { it.copy(id = it.id + 100) }, CompressionSettings.Optimal)
    private fun choice(chosen: Preset, picked: Boolean = false, originals: Originals = Originals.Remove, outputs: Outputs = Outputs()): ChoiceState {
        val choices = (Preset.builtIn + mine).map { PresetChoice(it, plan(if (picked) library.take(12) else library.take(24) + films, it.settings)) }
        return ChoiceState(choices, choices.first { it.preset == chosen }, choices.flatMapTo(HashSet()) { it.plan.items }.sumOf { it.sizeBytes }, offered, picked, originals = originals, outputs = outputs)
    }

    @Composable private fun Compress(chosen: Preset = Preset.Optimal, kept: Long = 0, picked: Boolean = false, originals: Originals = Originals.Remove, outputs: Outputs = Outputs()) =
        EveningTheme { CompressScreen(choice(chosen, picked, originals, outputs), kept, hasAv1 = true, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}) }
    @Composable private fun Pro(settings: CompressionSettings, kind: MediaKind) =
        EveningTheme { ProScreen(settings, Samples(), hasAv1 = true, {}, {}, {}, {}, startWith = kind) }
    private val halfway = CompressionProgress(1_014, 11_600_000_000, done = 640, gained = 7_400_000_000, compressed = 600, current = films[0], currentProgress = 0.4f)

    private val copying = halfway.copy(expectedGain = 0, gained = 0, originals = Originals.Keep)

    @Test fun compress() = check("compress") { Compress(kept = 2_100_000_000) }
    @Test fun compressPicked() = check("compress-picked") { Compress(picked = true) }
    @Test fun compressKeepOriginals() = check("compress-keep-originals") { Compress(originals = Originals.Keep) }
    private val outputs = Outputs(videos = "Pictures/Vidéos allégées/")
    @Test fun compressElsewhere() = check("compress-elsewhere") { Compress(outputs = outputs) }
    private val places = OutputState(
        outputs.videos, listOf(Folder("Pictures/Famille/", library.take(21), 0), Folder("Pictures/Vidéos allégées/", films, 0), Folder("Pictures/Voyages/", library.take(12), 0)),
        listOf(Folder("DCIM/Camera/", library, 0)), fromApps = true,
    )
    @Composable private fun Output(state: OutputState = places) = EveningTheme { OutputScreen(MediaKind.Video, state, {}, {}, {}) }
    @Test fun output() = check("output") { Output() }
    @Test fun outputUntouched() = check("output-untouched") { Output(places.copy(chosen = null)) }
    @Test fun outputLargeText() = check("output-large-text", fontScale = 2f) { Output(places.copy(originals = Originals.Keep)) }
    @Test fun pick() = check("pick") { Pick() }
    @Test fun pickLargeText() = check("pick-large-text", fontScale = 2f) { Pick() }
    @Test fun pickUnfolded() = check("pick-unfolded", before = { compose.onNodeWithText("Août 2026").performClick() }) { Pick() }
    @Test fun pickHeaviest() = check("pick-heaviest", before = { compose.onNodeWithText("Plus gros gains").performClick() }) { Pick() }
    @Test fun pickDropped() = check("pick-dropped") { Pick(emptySet(), leftAlone = 12, dropped = 12) }
    @Test fun pickLeftAlone() = check("pick-left-alone") { Pick(emptySet(), leftAlone = 12) }
    @Composable private fun Pick(
        picked: Set<Long> = library.filter { it.id in 1..4 || it.id in 100..110 }.mapTo(HashSet()) { it.id }, leftAlone: Int = 0, dropped: Int = 0,
    ) = EveningTheme { PickScreen(offered, picked, leftAlone, dropped, {}, {}, {}, {}, {}, {}) }
    @Test fun compressMine() = check("compress-mine") { Compress(mine) }
    @Test fun compressLargeText() = check("compress-large-text", fontScale = 2f) { Compress() }
    @Test fun proPhoto() = check("pro-photo") { Pro(CompressionSettings.Optimal, MediaKind.Photo) }
    @Test fun proPhotoJpeg() = check("pro-photo-jpeg") { Pro(CompressionSettings(PhotoSettings(PhotoGoal.Jpeg(60), 4, keepHdr = false)), MediaKind.Photo) }
    @Test fun proVideo() = check("pro-video") { Pro(CompressionSettings(video = VideoSettings(VideoGoal.Weight(16_000_000))), MediaKind.Video) }
    @Test fun proVideoLargeText() = check("pro-video-large-text", fontScale = 1.5f) { Pro(CompressionSettings.Optimal, MediaKind.Video) }
    @Test fun effect() = check("effect") {
        val picture = runBlocking { drawnImages.load(library[0], 1200)!! }
        val ready = EffectState.Result.Ready(picture, picture, 2_100_000, ExpectedLoss.None)
        EveningTheme { EffectScreen(EffectState(library[0], Preset.builtIn + mine, Preset.Optimal, ready, canChange = true), R.string.effect_keep, {}, {}, {}, {}) }
    }
    @Test fun effectNothingYet() = check("effect-nothing-yet") {
        val state = EffectState(null, Preset.builtIn, Preset.Optimal, EffectState.Result.NothingYet, canChange = true)
        EveningTheme { EffectScreen(state, R.string.effect_keep, {}, {}, {}, {}) }
    }
    @Test fun working() = check("working") { EveningTheme { WorkingScreen(halfway, {}, {}) } }
    @Test fun workingCopies() = check("working-copies") { EveningTheme { WorkingScreen(copying, {}, {}) } }
    @Test fun resultCopies() = check("result-copies") {
        EveningTheme { ResultScreen(copying.copy(running = false, current = null), 2_100_000_000, after, library.take(1), {}, {}, {}) }
    }
    @Test fun result() = check("result") {
        val end = halfway.copy(done = 1_014, running = false, current = null, skipped = mapOf(SkipReason.AlreadyLight to 31, SkipReason.WouldLose to 2))
        EveningTheme { ResultScreen(end, 11_400_000_000, after, library.take(1), {}, {}, {}) }
    }
    private val gone = Freed(11_400_000_000, StorageSpace(118_000_000_000, 128_000_000_000), 51_000_000_000, library.take(5))
    @Test fun freed() = check("freed") { EveningTheme { FreedScreen(gone) {} } }
    @Test @Config(qualifiers = "fr-w360dp-h740dp-420dpi")
    fun freedLargeText() = check("freed-large-text", fontScale = 1.5f) { EveningTheme { FreedScreen(gone) {} } }
    @Test fun freedHalfway() {
        compose.mainClock.autoAdvance = false
        check("freed-halfway", before = { compose.mainClock.advanceTimeBy(1_900) }) { EveningTheme { FreedScreen(gone) {} } }
    }
    @Test fun resultOutOfSpace() = check("result-out-of-space") {
        EveningTheme { ResultScreen(halfway.copy(running = false, current = null, outOfSpace = true), 11_400_000_000, after, library.take(1), {}, {}, {}) }
    }

    private val messy = room(someDiscarded)
    @Composable private fun MemoryPage(state: MemoryState = MemoryState(), room: RoomState = messy, savedAt: Instant? = Instant.parse("2026-08-20T12:00:00Z")) =
        MemoryScreen(room, library.take(2), state, savedAt, {}, {}, {})
    @Composable private fun Settings(noMailApp: Boolean = false) = SettingsScreen("1.0", messy, library.take(2), Language.Phone, noMailApp, {}, {}, {}, {}, {}, {})
    @Test fun settings() = check("settings") { Settings() }
    @Test fun settingsLanguage() {
        compose.setContent { CompositionLocalProvider(LocalMediaImages provides drawnImages) { AppTheme(false) { Settings() } } }
        compose.onNodeWithText("Langue").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/settings-language.png", RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f)))
    }
    @Test fun settingsLargeText() = check("settings-large-text", fontScale = 2f) { Settings(noMailApp = true) }
    @Test fun privacy() = check("privacy") { EveningTheme { PrivacyScreen {} } }
    @Test fun licenses() = check("licenses") { EveningTheme { LicensesScreen({}, {}) } }
    @Test fun license() = check("license") { EveningTheme { LicenseScreen(Work.MozJpeg, Work.MozJpeg.license(LocalContext.current), {}) } }
    @Test fun memory() = check("memory") { MemoryPage() }
    @Test fun memoryEveningProblem() = check("memory-evening-problem") { MemoryPage(MemoryState(problem = R.string.memory_too_recent), after) }
    @Test fun memoryLargeText() = check("memory-large-text", fontScale = 2f) { MemoryPage() }
    @Test fun meeting() = check("meeting") { MeetingScreen(MemoryState(), {}, {}) }
    @Test fun remembered() = check("remembered") { EveningTheme { RememberedScreen(Remembered(14, 1_230, 3, 9_000, 12)) {} } }
    @Test @Config(qualifiers = "fr-w360dp-h740dp-420dpi")
    fun rememberedLargeText() = check("remembered-large-text", fontScale = 1.5f) { EveningTheme { RememberedScreen(Remembered(14, 1_230, 3, 9_000, 12)) {} } }
    @Test fun rememberedNothing() = check("remembered-nothing") { EveningTheme { RememberedScreen(Remembered(0, 0, 0, 0, 9_000)) {} } }
}
