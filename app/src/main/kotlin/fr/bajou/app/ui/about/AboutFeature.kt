package fr.bajou.app.ui.about

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import fr.bajou.app.LanguageChoice
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.Navigator
import fr.bajou.app.ui.memory.MemoryRoute
import fr.bajou.app.ui.memory.MemoryViewModel
import kotlinx.serialization.Serializable

@Serializable data object SettingsRoute : NavKey
@Serializable data object PrivacyRoute : NavKey
@Serializable data object LicensesRoute : NavKey
@Serializable data class LicenseRoute(val work: Work) : NavKey

fun EntryProviderScope<NavKey>.aboutScreens(services: Services, navigator: Navigator) {
    entry<SettingsRoute> {
        val model = viewModel { MemoryViewModel(services) }
        val room by model.room.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        val activity = LocalActivity.current
        val choice = remember { LanguageChoice(context.applicationContext) }
        var language by remember { mutableStateOf(choice.value) }
        var noMailApp by rememberSaveable { mutableStateOf(false) }
        room?.let { (room, wall) ->
            SettingsScreen(
                version, room, wall, language, noMailApp,
                onLanguage = {
                    language = it
                    choice.value = it
                    if (Build.VERSION.SDK_INT < 33) activity?.recreate()
                },
                onMemory = { navigator.open(MemoryRoute) }, onPrivacy = { navigator.open(PrivacyRoute) },
                onWrite = { noMailApp = !context.write(version) }, onLicenses = { navigator.open(LicensesRoute) }, onBack = navigator::back,
            )
        } ?: BlurredRoom { Loading() }
    }
    entry<PrivacyRoute> { EveningTheme { PrivacyScreen(navigator::back) } }
    entry<LicensesRoute> { EveningTheme { LicensesScreen({ navigator.open(LicenseRoute(it)) }, navigator::back) } }
    entry<LicenseRoute> { route ->
        val context = LocalContext.current
        val text = remember { route.work.license(context) }
        EveningTheme { LicenseScreen(route.work, text, navigator::back) }
    }
}

/** Opens a message in the person's own mail app. False when there is none. */
private fun Context.write(version: String): Boolean = try {
    startActivity(
        Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", getString(R.string.about_address), null))
            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.about_version, version)),
    )
    true
} catch (_: ActivityNotFoundException) {
    false
}
