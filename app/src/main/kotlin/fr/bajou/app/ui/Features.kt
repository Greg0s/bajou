package fr.bajou.app.ui

import android.app.Activity
import android.content.IntentSender
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import fr.bajou.app.Services
import fr.bajou.app.ui.choose.choose
import fr.bajou.app.ui.compress.compress
import fr.bajou.app.ui.dates.dates
import fr.bajou.app.ui.folders.foldersFeature
import fr.bajou.app.ui.routines.routines
import fr.bajou.core.media.MediaItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach

/**
 * The features next to sorting, in the order of their tiles on the home screen.
 * Each one is a function in its own package, `fr.bajou.app.ui.<feature>`, and adds a single line here.
 */
fun features(services: Services): List<Feature> = listOf(
    choose(services),
    compress(services),
    foldersFeature(services),
    dates(services),
    routines(services),
)

/** A tile on the home screen and the screens behind it. */
class Feature(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    /** Opened by the tile. */
    val route: NavKey,
    /** What is left to do, in the unit of the feature: files, series, bytes. 0 shows a check mark, null means still counting. */
    left: Flow<Long?>,
    /** The line under the label, such as "31 sans lieu" or "Tout est en ordre". */
    val describe: @Composable (left: Long) -> String,
    /** Shown under the photo while sorting, such as the folders to file it in. `keep` does the same as the "Garder" button. */
    val whileSorting: SortingExtra? = null,
    /** Offered once a lot is sorted, about the files just kept. */
    val afterSorting: AfterSorting? = null,
    /** Declares every screen of the feature, one `entry<SomeRoute> { }` each. */
    val screens: EntryProviderScope<NavKey>.(Navigator) -> Unit,
) {
    /** Shown at once when the person comes back to the home screen, until it is counted again. */
    var lastLeft: Long? = null
        private set
    val left: Flow<Long?> = left.onEach { lastLeft = it }
}

typealias SortingExtra = @Composable (item: MediaItem, keep: () -> Unit) -> Unit

class AfterSorting(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    /** Hides the button while there is nothing to do. */
    val visible: Flow<Boolean> = flowOf(true),
    val route: (keptIds: List<Long>) -> NavKey,
)

/** Moves between screens. */
class Navigator(private val stack: NavBackStack<NavKey>) {
    /** A double tap must not open the same screen twice. */
    fun open(route: NavKey) { if (stack.lastOrNull() != route) stack.add(route) }

    /** Home always stays, whatever the number of taps on "back". */
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }

    /** Opens [route] in place of the current screen. */
    fun replace(route: NavKey) { back(); open(route) }
}

/** Shows a question built by `MediaRequests`. [onAnswer] receives whether the person accepted. */
@Composable
fun rememberSystemQuestion(onAnswer: (accepted: Boolean) -> Unit): (IntentSender) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        onAnswer(it.resultCode == Activity.RESULT_OK)
    }
    return { launcher.launch(IntentSenderRequest.Builder(it).build()) }
}
