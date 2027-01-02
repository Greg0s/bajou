package fr.bajou.app.ui.routines

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.Feature
import fr.bajou.app.ui.formatDay
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.formatTime
import fr.bajou.app.ui.is24Hour
import fr.bajou.app.ui.rememberSystemQuestion
import fr.bajou.core.compress.Originals
import fr.bajou.core.routines.NightBlock
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.RoutineMemory
import fr.bajou.core.routines.WeeklyTime
import fr.bajou.data.MediaRequests
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object RoutinesRoute : NavKey

/** What Android lets the routines do. It can change in the settings at any time. */
private data class Allowed(val media: Boolean, val notifications: Boolean) {
    fun lets(routine: Routine) = if (routine == Routine.Night) media else notifications
}

private fun allowed(context: Context, services: Services) =
    Allowed(services.routines.access.silent, context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())

class RoutinesViewModel(private val services: Services) : ViewModel() {
    /** Null until the library has been read. `on` still has to be matched with what Android allows. */
    val state = combine(services.routines.memory, services.triage.overview, services.wall.photos, services.compression.store.originals) { memory, overview, wall, originals ->
        RoutinesState(overview.room, wall, memory.active, memory.lastNight, memory.block == NightBlock.NoSpace, memory.weeklyAt, originals == Originals.Keep)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun turn(routine: Routine, on: Boolean) = services.routines.turn(routine, on)
    fun remindAt(at: WeeklyTime) = services.routines.remindAt(at)
}

fun routines(services: Services) = Feature(
    label = R.string.routines, icon = R.drawable.ic_clock, route = RoutinesRoute,
    left = services.routines.memory.map { if (it.active.isEmpty()) 1L else 0L },
    describe = { tileText(services.routines.memory.collectAsStateWithLifecycle().value) },
) { navigator ->
    entry<RoutinesRoute> {
        val model = viewModel { RoutinesViewModel(services) }
        val state by model.state.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val activity = LocalActivity.current
        var allowed by remember { mutableStateOf(allowed(context, services)) }
        /** The routine being switched on, until Android's answer. */
        var wanted by rememberSaveable { mutableStateOf<Routine?>(null) }
        /** A dialog explains before the person leaves for the settings. */
        var explaining by rememberSaveable { mutableStateOf(false) }

        fun answered() {
            allowed = allowed(context, services)
            wanted?.takeIf(allowed::lets)?.let { model.turn(it, true); wanted = null; explaining = false }
        }
        val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            answered()
            if (wanted != null) {
                // Someone who just refused is left alone. When Android did not even ask, only the settings are left.
                val refused = activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
                if (refused) wanted = null else explaining = true
            }
        }
        LifecycleResumeEffect(Unit) { answered(); onPauseOrDispose {} }

        EveningTheme {
            RoutinesScreen(
                state?.let { shown -> shown.copy(on = shown.on.filterTo(HashSet(), allowed::lets)) }, onBack = navigator::back, onRemindAt = model::remindAt,
                onTurn = { routine, on ->
                    if (!on) model.turn(routine, false)
                    else {
                        wanted = routine
                        when {
                            allowed.lets(routine) -> answered()
                            routine != Routine.Night && Build.VERSION.SDK_INT >= 33 -> askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else -> explaining = true
                        }
                    }
                },
            )
            val routine = wanted
            if (explaining && routine != null) Explanation(
                if (routine == Routine.Night) R.string.ask_media_title else R.string.ask_notifications_title,
                if (routine == Routine.Night) R.string.ask_media_text else R.string.ask_notifications_text,
                onDismiss = { explaining = false; wanted = null },
                onSettings = { explaining = false; context.startActivity(settings(context, routine)) },
            )
        }
    }
}

private fun settings(context: Context, routine: Routine) =
    if (routine == Routine.Night) Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.fromParts("package", context.packageName, null))
    else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

@Composable
fun Explanation(@StringRes title: Int, @StringRes text: Int, onDismiss: () -> Unit, onSettings: () -> Unit) = AlertDialog(
    onDismiss,
    confirmButton = { TextButton(onSettings) { Text(stringResource(R.string.ask_open_settings)) } },
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    title = { Text(stringResource(title)) }, text = { Text(stringResource(text)) },
)

@Composable
private fun tileText(memory: RoutineMemory): String {
    val night = memory.lastNight?.takeIf { Routine.Night in memory.active && it.endedAt > Instant.now() - Duration.ofHours(18) }
    return when {
        night != null -> stringResource(R.string.routines_tile_gained, formatSize(night.gained))
        Routine.Weekly in memory.active -> stringResource(R.string.routines_tile_weekly, formatDay(memory.weeklyAt.day), formatTime(memory.weeklyAt.time, is24Hour()))
        Routine.Night in memory.active -> stringResource(R.string.routines_tile_night)
        Routine.RightAfter in memory.active -> stringResource(R.string.routines_tile_right_after)
        else -> stringResource(R.string.routines_tile_none)
    }
}

/**
 * Android opens files to the app only from a screen, and forgets it when the phone restarts. So each time the app is shown,
 * it asks for the files of the coming nights. The person sees no question: `toUnlock` is empty when there would be one.
 */
@Composable
fun UnlockForNights(services: Services) {
    val ask = rememberSystemQuestion {}
    val active by services.routines.memory.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Routine.Night in active.active) {
        val work = lifecycleScope.launch {
            val files = services.routines.toUnlock(MediaRequests.MAX_ITEMS)
            if (files.isNotEmpty()) ask(services.requests.edit(files))
        }
        onPauseOrDispose { work.cancel() }
    }
}
