package fr.bajou.app

import android.graphics.BitmapFactory
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.choose.CopiesScreen
import fr.bajou.app.ui.choose.CopiesState
import fr.bajou.core.copies.CopyChoice
import fr.bajou.core.copies.CopyGroup
import fr.bajou.core.copies.Fingerprint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.Pictures
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import fr.bajou.data.MediaImages
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class CopiesScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val drawings = mapOf(1L to Pictures.family[2], 2L to Pictures.solo[4], 4L to Pictures.group[1])
    private val images = MediaImages { item, side ->
        drawings[item.id % 100]?.let { name -> Pictures.bytes(name).let { BitmapFactory.decodeByteArray(it, 0, it.size) } } ?: drawnImages.load(item, side)
    }
    private val whatsApp = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/"

    private fun group(vararg copies: MediaItem, kept: Set<Int> = setOf(0)) =
        CopyChoice(CopyGroup(Fingerprint("${copies[0].id}"), copies.toList()), kept.mapTo(HashSet()) { copies[it].key })

    private val choices = listOf(
        group(video(3, "2026-07-14", 412_000_000), video(103, "2026-07-14", 412_000_000, "Download/")),
        group(photo(1, "2026-08-12", 5_200_000, "Pictures/Vacances/"), photo(101, "2026-08-12", 5_200_000), photo(201, "2026-08-12", 5_200_000, whatsApp)),
        group(photo(4, "2026-06-21", 4_800_000), photo(104, "2026-06-21", 4_800_000, "Pictures/Famille/"), kept = setOf(0, 1)),
        group(photo(2, "2026-05-02", 3_100_000), photo(102, "2026-05-02", 3_100_000).copy(name = "PXL_2 (1).jpg")),
        group(photo(7, "2026-04-18", 2_900_000), photo(107, "2026-04-18", 2_900_000, whatsApp)),
    )

    private fun hasClickLabel(label: String) = SemanticsMatcher(label) { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    private fun check(name: String, state: CopiesState, fontScale: Float = 1f, before: () -> Unit = {}) {
        compose.setContent {
            CompositionLocalProvider(LocalMediaImages provides images, LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(false) { CopiesScreen(state, { _, _ -> }, {}, {}, {}) }
            }
        }
        compose.waitForIdle()
        before()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            "src/test/screenshots/$name.png", RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f)),
        )
    }

    @Test fun choosing() = check("copies", CopiesState(choices, searching = false, series = 12))
    @Test fun enlarged() = check("copies-enlarged", CopiesState(choices.drop(1), searching = false, series = 0)) {
        compose.onAllNodes(hasClickLabel("Agrandir")).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Copie 1 sur 3", substring = true).assertExists()
        compose.onRoot().performTouchInput { swipeLeft() }
    }
    @Test fun comparing() = check("copies-comparing", CopiesState(choices, searching = false, series = 12, compared = 3))
    @Test fun largeText() = check("copies-large-text", CopiesState(choices.drop(1), searching = true, series = 0), fontScale = 2f)
}
