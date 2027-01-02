package fr.bajou.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import fr.bajou.app.Services
import fr.bajou.app.ui.about.SettingsRoute
import fr.bajou.app.ui.about.aboutScreens
import fr.bajou.app.ui.compress.RepairCutReplacement
import fr.bajou.app.ui.memory.Meeting
import fr.bajou.app.ui.memory.memoryScreens
import fr.bajou.app.ui.routines.UnlockForNights
import fr.bajou.core.triage.LotId
import fr.bajou.data.MediaAccess
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute : NavKey
@Serializable data class SortRoute(val lot: String) : NavKey
@Serializable data object ReviewRoute : NavKey
@Serializable data object LotsRoute : NavKey

/** Shows the welcome screen until the person gives access to photos, then the app, behind the [curtain] at first. */
@Composable
fun App(services: Services, curtain: Curtain? = null) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(MediaAccess.current(context)) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = MediaAccess.current(context)
        refused = access == MediaAccess.None
        services.library.refresh()
    }
    // The person can come back from the system settings with another access, or from an app that changed files.
    LifecycleResumeEffect(Unit) {
        access = MediaAccess.current(context)
        services.library.refresh()
        onPauseOrDispose {}
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (access == MediaAccess.None) LaunchedEffect(curtain) { curtain?.ready = true }
        CompositionLocalProvider(LocalCurtain provides curtain) { if (access == MediaAccess.None) WelcomeScreen(
            refused, onAllow = { ask.launch(MediaAccess.permissions().toTypedArray()) },
            onSettings = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
        ) else Meeting(services, onReady = { curtain?.ready = true }) {
            Navigation(services, access == MediaAccess.Partial, onReady = { curtain?.ready = true }) { ask.launch(MediaAccess.permissions().toTypedArray()) }
        } }
        curtain?.let { CurtainLayer(it) }
    }
}

/** Calls [onReady] once the home screen knows the photos. */
@Composable
fun Navigation(services: Services, partialAccess: Boolean, onReady: () -> Unit = {}, onChangeAccess: () -> Unit) {
    val stack = rememberNavBackStack(HomeRoute)
    val navigator = remember(stack) { Navigator(stack) }
    val features = remember(services) { features(services) }
    val rooms = remember { mutableIntStateOf(0) }
    SystemBarIcons(light = isSystemInDarkTheme() || rooms.intValue > 0)
    UnlockForNights(services)
    RepairCutReplacement(services)
    val sparks = remember { Sparks() }
    val emptyFrame by services.wall.hasRoom.collectAsStateWithLifecycle(false)
    CompositionLocalProvider(LocalMediaImages provides services.images, LocalRoomsOnScreen provides rooms, LocalSparks provides sparks, LocalEmptyFrame provides emptyFrame) {
        NavDisplay(
            backStack = stack,
            // Seen through a page that is being covered.
            modifier = Modifier.background(Palette.Ink),
            onBack = navigator::back,
            transitionSpec = { pageOpens() },
            popTransitionSpec = { pageCloses() },
            predictivePopTransitionSpec = { edge -> pageFollowsFinger(edge) },
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator(), remember { opaquePages() }),
            entryProvider = entryProvider {
                entry<HomeRoute> {
                    val model = viewModel { HomeViewModel(services.triage, services.wall, services.storage) }
                    val state by model.state.collectAsStateWithLifecycle()
                    LaunchedEffect(state == null) { if (state != null) onReady() }
                    HomeScreen(
                        state, partialAccess, featureTiles(features, navigator),
                        onSort = { navigator.open(SortRoute(it.code)) }, onLots = { navigator.open(LotsRoute) },
                        onReview = { navigator.open(ReviewRoute) }, onChangeAccess, model.frames, onSettings = { navigator.open(SettingsRoute) },
                    )
                }
                entry<LotsRoute> {
                    val overview by services.triage.overview.collectAsStateWithLifecycle(null)
                    LotsScreen(
                        overview, onSort = { navigator.open(SortRoute(it.code)) }, onReview = { navigator.open(ReviewRoute) }, onBack = navigator::back,
                    )
                }
                entry<SortRoute> { route ->
                    val lot = LotId.parse(route.lot)!!
                    val model = viewModel { SortViewModel(services.triage, services.wall, services.sortModes, lot) }
                    val state by model.state.collectAsStateWithLifecycle()
                    SortScreen(
                        lot, state, model, onBack = navigator::back, onReview = { navigator.replace(ReviewRoute) },
                        whileSorting = features.mapNotNull { it.whileSorting },
                        next = nextSteps(features, navigator),
                    )
                }
                entry<ReviewRoute> {
                    val model = viewModel { ReviewViewModel(services.triage, services.wall) }
                    val state by model.state.collectAsStateWithLifecycle()
                    val ask = rememberSystemQuestion { model.trashAnswered() }
                    ReviewScreen(
                        state, model::toggle, onBack = navigator::back,
                        onConfirm = {
                            val items = model.requestTrash()
                            if (items.isNotEmpty()) ask(services.requests.trash(items))
                        },
                    )
                }
                aboutScreens(services, navigator)
                memoryScreens(services, navigator)
                for (feature in features) feature.screens(this, navigator)
            },
        )
        SparkLayer(sparks, Modifier.fillMaxSize())
    }
}

/** A page slides over another one: nothing may show through it. */
private fun opaquePages() = NavEntryDecorator<NavKey> { page ->
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { page.Content() }
}

/** The clock and the battery stay readable: the room behind them is dark, whatever the phone's setting. */
@Composable
internal fun SystemBarIcons(light: Boolean) {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    LaunchedEffect(light) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = !light
        bars.isAppearanceLightNavigationBars = !light
    }
}
