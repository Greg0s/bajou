package fr.bajou.app.ui.memory

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Celebrate
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.PressableTile
import fr.bajou.app.ui.RoomBackground
import fr.bajou.app.ui.RoomPage
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.compress.pane
import fr.bajou.app.ui.formatDate
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.roomPanel
import fr.bajou.core.backup.Remembered
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.RoomState
import java.time.Instant

@Composable
fun AboutScreen(version: String, room: RoomState, wall: List<MediaItem>, onMemory: () -> Unit, onBack: () -> Unit) = PanelPage(R.string.about, room, wall, onBack) { glass ->
    Line(glass, R.drawable.ic_box, stringResource(R.string.memory_title), stringResource(R.string.memory_row), onClick = onMemory)
    Text(stringResource(R.string.about_version, version), Modifier.padding(8.dp, 0.dp, 8.dp, 4.dp), color = glass.softText, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun MemoryScreen(
    room: RoomState, wall: List<MediaItem>, state: MemoryState, savedAt: Instant?, onSave: () -> Unit, onRestore: () -> Unit, onBack: () -> Unit,
) = PanelPage(R.string.memory_title, room, wall, onBack) { glass ->
    Column(Modifier.padding(8.dp, 4.dp), Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.memory_why), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.memory_text), color = glass.softText, style = MaterialTheme.typography.bodyMedium)
    }
    MainButton(stringResource(R.string.memory_save), enabled = !state.busy, onClick = onSave)
    Line(glass, R.drawable.ic_file_open, stringResource(R.string.memory_restore), stringResource(R.string.memory_restore_row), onClick = onRestore)
    val note = Modifier.padding(8.dp, 0.dp, 8.dp, 4.dp).semantics { liveRegion = LiveRegionMode.Polite }
    if (state.problem != null) Text(stringResource(state.problem), note, style = MaterialTheme.typography.bodyMedium)
    else Text(
        when {
            savedAt == null -> stringResource(R.string.memory_no_photo)
            formatDate(savedAt) == formatDate(Instant.now()) -> stringResource(R.string.memory_saved_today)
            else -> stringResource(R.string.memory_saved_on, formatDate(savedAt))
        },
        note, color = glass.softText, style = MaterialTheme.typography.bodySmall,
    )
}

/** Shown once, after the access to photos: files must be there to be recognized. */
@Composable
fun MeetingScreen(state: MemoryState, onStart: () -> Unit, onRestore: () -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center,
) {
    Image(painterResource(R.drawable.hamster_full), null, Modifier.size(180.dp))
    Spacer(Modifier.height(16.dp))
    Text(stringResource(R.string.meeting_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(12.dp))
    Text(stringResource(state.problem ?: R.string.meeting_text), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(32.dp))
    MainButton(stringResource(R.string.meeting_start), enabled = !state.busy, onClick = onStart)
    Spacer(Modifier.height(8.dp))
    TextButton(
        onRestore, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !state.busy,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
    ) { Text(stringResource(R.string.memory_restore), style = MaterialTheme.typography.titleMedium) }
}

@Composable
fun RememberedScreen(back: Remembered, onDone: () -> Unit) = BlurredRoom {
    Celebrate(!back.nothing)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp, 24.dp, 24.dp, 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
            Text(
                stringResource(if (back.nothing) R.string.restored_nothing else R.string.restored_title), Modifier.fillMaxWidth().semantics { heading() },
                textAlign = TextAlign.Center, style = MaterialTheme.typography.displaySmall,
            )
            Image(painterResource(if (back.nothing) R.drawable.hamster_half else R.drawable.hamster_free), null, Modifier.padding(vertical = 16.dp).size(236.dp))
            Column(Modifier.fillMaxWidth().pane(Glass.Evening, 28.dp).padding(18.dp), Arrangement.spacedBy(12.dp)) {
                if (back.months > 0) Fact(R.drawable.ic_cards, plural(R.plurals.restored_months, back.months))
                if (back.handled > 0) Fact(R.drawable.ic_shrink, plural(R.plurals.restored_handled, back.handled))
                if (back.folders > 0) Fact(R.drawable.ic_folder, plural(R.plurals.restored_folders, back.folders))
                Fact(R.drawable.ic_sliders, stringResource(R.string.restored_settings))
                if (back.missing > 0) Text(plural(R.plurals.restored_missing, back.missing), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(16.dp))
        MainButton(stringResource(R.string.done), onClick = onDone)
    }
}

@Composable
private fun Fact(@DrawableRes icon: Int, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(icon), null)
    Text(text, style = MaterialTheme.typography.titleMedium)
}

/** A panel at the bottom of the room, under the title of the page. */
@Composable
private fun PanelPage(title: Int, room: RoomState, wall: List<MediaItem>, onBack: () -> Unit, panel: @Composable (Glass) -> Unit) = RoomBackground(room, wall) { haze ->
    val glass = if (room.lit) Glass.Evening else Glass.Day
    RoomPage({ ScreenHeader(stringResource(title), onBack) }, {
        CompositionLocalProvider(LocalContentColor provides glass.text) {
            Column(Modifier.padding(12.dp).fillMaxWidth().roomPanel(glass, haze).padding(12.dp), Arrangement.spacedBy(12.dp)) { panel(glass) }
        }
    })
}

@Composable
private fun Line(glass: Glass, @DrawableRes icon: Int, title: String, text: String, onClick: () -> Unit) = PressableTile(onClick, glass, Modifier.fillMaxWidth()) {
    Row(Modifier.padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(painterResource(icon), null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, color = glass.softText, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(painterResource(R.drawable.ic_next), null, tint = glass.softText)
    }
}
