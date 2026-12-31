package fr.bajou.app.ui.memory

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.Navigator
import fr.bajou.app.ui.Scenes
import fr.bajou.app.ui.SystemBarIcons
import fr.bajou.core.backup.BackupFile
import fr.bajou.core.backup.Remembered
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object AboutRoute : NavKey
@Serializable data object MemoryRoute : NavKey

/** [problem] is a sentence, [remembered] what a file has just given back. */
data class MemoryState(val busy: Boolean = false, @StringRes val problem: Int? = null, val remembered: Remembered? = null)

class MemoryViewModel(private val services: Services) : ViewModel() {
    val state = MutableStateFlow(MemoryState())

    /** The room behind the page. Null while the library is being read. */
    val room = combine(services.triage.overview, services.wall.photos) { overview, wall -> overview.room to wall }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun save(place: Uri) = work {
        val backup = services.memory.gather()
        try { services.backups.write(place, backup) } catch (_: IOException) { return@work MemoryState(problem = R.string.memory_not_saved) }
        services.memory.saved(backup)
        MemoryState()
    }

    fun restore(place: Uri) = work {
        try {
            MemoryState(remembered = services.memory.restore(services.backups.read(place)))
        } catch (e: BackupFile.Unreadable) {
            MemoryState(problem = when (e.problem) {
                BackupFile.Problem.NotABackup -> R.string.memory_other_file
                BackupFile.Problem.Damaged -> R.string.memory_damaged
                BackupFile.Problem.TooRecent -> R.string.memory_too_recent
            })
        } catch (_: IOException) {
            MemoryState(problem = R.string.memory_not_opened)
        }
    }

    fun close() { state.value = MemoryState() }
    fun failed(@StringRes problem: Int) { state.value = MemoryState(problem = problem) }

    /** Leaving the page must not cut the work halfway. */
    private fun work(run: suspend () -> MemoryState) {
        if (state.value.busy) return
        state.update { MemoryState(busy = true) }
        services.background.launch { state.value = run() }
    }
}

/** Android's own screens to pick where the file goes, and which one to open. */
private class Pickers(val save: () -> Unit, val open: () -> Unit)

@Composable
private fun rememberPickers(model: MemoryViewModel): Pickers {
    val name = stringResource(R.string.memory_file, LocalDate.now())
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { if (it != null) model.save(it) }
    // Any kind of file: each app that keeps files names this one its own way.
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) model.restore(it) }
    return Pickers(
        save = { try { save.launch(name) } catch (_: ActivityNotFoundException) { model.failed(R.string.memory_not_saved) } },
        open = { try { open.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { model.failed(R.string.memory_not_opened) } },
    )
}

fun EntryProviderScope<NavKey>.memoryScreens(services: Services, navigator: Navigator) {
    entry<AboutRoute> {
        val model = viewModel { MemoryViewModel(services) }
        val room by model.room.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        room?.let { (room, wall) ->
            AboutScreen(version, room, wall, onMemory = { navigator.open(MemoryRoute) }, onBack = navigator::back)
        } ?: BlurredRoom { Loading() }
    }
    entry<MemoryRoute> {
        val model = viewModel { MemoryViewModel(services) }
        val state by model.state.collectAsStateWithLifecycle()
        val room by model.room.collectAsStateWithLifecycle()
        val notes by services.memory.notes.collectAsStateWithLifecycle()
        val pickers = rememberPickers(model)
        Scenes(state.remembered, key = { it != null }) { remembered ->
            if (remembered != null) {
                BackHandler(onBack = navigator::home)
                EveningTheme { RememberedScreen(remembered, onDone = navigator::home) }
            } else room?.let { (room, wall) ->
                MemoryScreen(room, wall, state, notes.savedAt, pickers.save, pickers.open, navigator::back)
            } ?: BlurredRoom { Loading() }
        }
    }
}

/** On the very first opening, offers to bring back a backup before showing the [app]. */
@Composable
fun Meeting(services: Services, onReady: () -> Unit = {}, app: @Composable () -> Unit) {
    val notes by services.memory.notes.collectAsStateWithLifecycle()
    val first by produceState(if (notes.met) false else null) { value = services.memory.firstMeeting() }
    val model = viewModel { MemoryViewModel(services) }
    val state by model.state.collectAsStateWithLifecycle()
    if (first == null) return
    val pickers = rememberPickers(model)
    // The app is shown from this single place, met or not: Android gives back the screen left open only to the same place.
    // The backup is known as soon as it is read, but the person still has to see what came back.
    val stage = if (state.remembered != null) 1 else if (first == false || notes.met && !state.busy) 2 else 0
    if (stage < 2) {
        LaunchedEffect(Unit) { onReady() }
        SystemBarIcons(light = isSystemInDarkTheme() || stage == 1)
    }
    Scenes(stage to state, key = { it.first }) { (stage, state) ->
        when (stage) {
            0 -> MeetingScreen(state, onStart = services.memory::meet, onRestore = pickers.open)
            1 -> { BackHandler(onBack = model::close); EveningTheme { RememberedScreen(state.remembered!!, onDone = model::close) } }
            else -> app()
        }
    }
}
