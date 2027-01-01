package fr.bajou.app.ui.folders

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.bajou.app.R
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.formatCount
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.saveForSure
import fr.bajou.app.ui.springy
import fr.bajou.core.folders.Filing
import fr.bajou.core.folders.Folder
import fr.bajou.core.folders.folderName
import fr.bajou.core.folders.isCamera
import fr.bajou.core.folders.newFolderPath
import fr.bajou.core.media.MediaItem
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@Composable
fun folderLabel(path: String) = if (isCamera(path)) stringResource(R.string.folders_camera) else folderName(path).ifEmpty { stringResource(R.string.folders_root) }

/** Name of a place of [FolderRoute]. */
@Composable
fun placeLabel(place: String) = when (place) {
    SCREENSHOTS -> stringResource(R.string.lot_screenshots)
    SMALL_FOLDERS -> stringResource(R.string.folders_small_title)
    else -> folderLabel(place)
}

/** A pane over a room that is already blurred: it needs no blur of its own. */
fun Modifier.pane(shape: RoundedCornerShape = RoundedCornerShape(32.dp)) = background(Glass.Day.pane, shape).border(1.dp, Glass.Day.edge, shape)

@Composable
fun MoveProgress(state: MoveState, modifier: Modifier = Modifier) = when (state) {
    MoveState.Idle -> Unit
    is MoveState.Moving -> Text(
        stringResource(R.string.move_progress, formatCount(state.done), formatCount(state.total)), modifier, style = MaterialTheme.typography.bodyLarge,
    )
    is MoveState.Done -> Column(modifier, Arrangement.spacedBy(4.dp)) {
        if (state.moved > 0) Text(plural(R.plurals.move_done, state.moved), style = MaterialTheme.typography.bodyLarge)
        if (state.failed > 0) Text(plural(R.plurals.move_failed, state.failed), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun TrashResult(state: TrashState.Done, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(4.dp)) {
    if (state.trashed > 0) Text(plural(R.plurals.review_trashed, state.trashed), style = MaterialTheme.typography.bodyLarge)
    if (state.failed > 0) Text(plural(R.plurals.folder_trash_failed, state.failed), style = MaterialTheme.typography.bodyLarge)
}

/** Says what leaves and what stays. Android may ask nothing after it, when the person allowed the app to manage photos. */
@Composable
fun DeleteFolderDialog(state: FolderState, onDelete: () -> Unit, onClose: () -> Unit) = AlertDialog(
    onClose,
    title = { Text(stringResource(R.string.folder_delete_title, placeLabel(state.place))) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            val count = state.items.size
            Text(pluralStringResource(R.plurals.folder_delete_files, count, formatCount(count), formatSize(state.items.sumOf { it.sizeBytes })), style = MaterialTheme.typography.bodyLarge)
            if (state.warnAboutApp) Text(stringResource(R.string.folder_delete_app), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.folder_delete_rest), style = MaterialTheme.typography.bodyMedium)
        }
    },
    confirmButton = { TextButton({ onClose(); onDelete() }) { Text(plural(R.plurals.review_confirm, state.items.size)) } },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
)

@Composable
fun NewFolderDialog(onCreate: (String) -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val valid = newFolderPath(name) != null
    AlertDialog(
        onClose,
        title = { Text(stringResource(R.string.new_folder)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                val error = !valid && name.isNotBlank()
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.new_folder_name)) }, singleLine = true, isError = error,
                    supportingText = if (error) ({ Text(stringResource(R.string.new_folder_invalid)) }) else null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Text(stringResource(R.string.new_folder_backup), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton({ onCreate(name); onClose() }, enabled = valid) { Text(stringResource(R.string.new_folder_create)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.new_folder_close)) } },
    )
}

/** Picks one of the person's folders, or leads to a new one. */
@Composable
fun ChooseFolderDialog(folders: List<Folder>, onChoose: (String) -> Unit, onNew: () -> Unit, onClose: () -> Unit) = AlertDialog(
    onClose,
    title = { Text(stringResource(R.string.folder_choose)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for (folder in folders) Surface({ onClose(); onChoose(folder.path) }, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.heightIn(min = 56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_folder), null)
                    Text(folder.name, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    },
    confirmButton = { TextButton({ onClose(); onNew() }) { Text(stringResource(R.string.new_folder)) } },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.new_folder_close)) } },
)

class FolderChipsModel(private val filing: Filing) : ViewModel() {
    /** Null until they have been read. */
    val folders = filing.folders.map { it.mine }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun file(item: MediaItem, folder: String) = saveForSure { filing.plan(item, folder) }
    fun fileInNew(item: MediaItem, name: String) = saveForSure { filing.create(name)?.let { filing.plan(item, it) } }

    /** A file shown for sorting has no place yet: a former plan was undone. */
    fun clear(item: MediaItem) = saveForSure { filing.unplan(item.key) }
}

/** One tap keeps the photo and remembers its folder. It moves later, with the others. */
@Composable
fun FolderChips(filing: Filing, item: MediaItem, keep: () -> Unit) {
    val model = viewModel { FolderChipsModel(filing) }
    val folders by model.folders.collectAsStateWithLifecycle()
    LaunchedEffect(item.key) { model.clear(item) }
    folders?.let { list -> FolderChips(list, onChoose = { model.file(item, it); keep() }, onCreate = { model.fileInNew(item, it); keep() }) }
}

@Composable
fun FolderChips(folders: List<Folder>, onChoose: (String) -> Unit, onCreate: (String) -> Unit) {
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) NewFolderDialog(onCreate) { naming = false }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp),
    ) {
        for (folder in folders) Chip(folder.name, stringResource(R.string.file_in, folder.name)) { onChoose(folder.path) }
        Chip(stringResource(R.string.new_folder), null) { naming = true }
    }
}

@Composable
private fun Chip(label: String, description: String?, onClick: () -> Unit) =
    Surface(onClick, Modifier.springy(), color = Glass.Day.pane, contentColor = Glass.Day.text, shape = CircleShape) {
        Row(Modifier.heightIn(min = 48.dp).padding(12.dp, 0.dp, 16.dp, 0.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(22.dp))
            Text(
                label, if (description == null) Modifier else Modifier.semantics { contentDescription = description }, style = MaterialTheme.typography.labelLarge,
            )
        }
    }
