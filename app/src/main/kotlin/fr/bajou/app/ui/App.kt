package fr.bajou.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import fr.bajou.app.Services
import fr.bajou.core.triage.LotId
import fr.bajou.data.MediaAccess
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute : NavKey
@Serializable data class SortRoute(val lot: String) : NavKey
@Serializable data object ReviewRoute : NavKey

/** Shows the welcome screen until the person gives access to photos, then the app. */
@Composable
fun App(services: Services) {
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
        if (access == MediaAccess.None) WelcomeScreen(
            refused, onAllow = { ask.launch(MediaAccess.permissions().toTypedArray()) },
            onSettings = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
        ) else Navigation(services, access == MediaAccess.Partial) { ask.launch(MediaAccess.permissions().toTypedArray()) }
    }
}

@Composable
fun Navigation(services: Services, partialAccess: Boolean, onChangeAccess: () -> Unit) {
    val stack = rememberNavBackStack(HomeRoute)
    val navigator = remember(stack) { Navigator(stack) }
    val features = remember(services) { features(services) }
    SystemBarIcons(light = isSystemInDarkTheme() || stack.lastOrNull() != ReviewRoute)
    CompositionLocalProvider(LocalMediaImages provides services.images) {
        NavDisplay(
            backStack = stack,
            onBack = navigator::back,
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
            entryProvider = entryProvider {
                entry<HomeRoute> {
                    val model = viewModel { HomeViewModel(services.triage) }
                    val overview by model.state.collectAsStateWithLifecycle()
                    HomeScreen(
                        overview, partialAccess, featureTiles(features, navigator),
                        onSort = { navigator.open(SortRoute(it.code)) }, onReview = { navigator.open(ReviewRoute) }, onChangeAccess,
                    )
                }
                entry<SortRoute> { route ->
                    val lot = LotId.parse(route.lot)!!
                    val model = viewModel { SortViewModel(services.triage, lot) }
                    val state by model.state.collectAsStateWithLifecycle()
                    SortScreen(
                        lot, state, model::decide, model::undo, onBack = navigator::back, onReview = { navigator.replace(ReviewRoute) },
                        whileSorting = features.mapNotNull { it.whileSorting },
                        next = features.firstNotNullOfOrNull { it.afterSorting }?.let { after -> NextStep(after.label) { navigator.replace(after.route(it)) } },
                    )
                }
                entry<ReviewRoute> {
                    val model = viewModel { ReviewViewModel(services.triage) }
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
                for (feature in features) feature.screens(this, navigator)
            },
        )
    }
}

/** The room is dark behind the clock and the battery, whatever the phone's setting. */
@Composable
private fun SystemBarIcons(light: Boolean) {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    LaunchedEffect(light) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = !light
        bars.isAppearanceLightNavigationBars = !light
    }
}
