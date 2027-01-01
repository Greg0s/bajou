package fr.bajou.app.ui.compress

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.folders.NewFolderDialog
import fr.bajou.app.ui.folders.folderLabel
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.springy
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.folders.Folder
import fr.bajou.core.folders.belongsToAnApp
import fr.bajou.core.folders.canReceive
import fr.bajou.core.folders.isCamera
import fr.bajou.core.folders.sameFolder
import fr.bajou.core.media.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OutputState(
    /** Null for the folder of the original. */
    val chosen: String?,
    val mine: List<Folder>, val others: List<Folder>, val originals: Originals = Originals.Remove,
    /** Some files belong to a messaging app, which shows them no more once they have moved. */
    val fromApps: Boolean = false,
)

class OutputViewModel(services: Services, private val kind: MediaKind) : ViewModel() {
    private val store = services.compression.store
    private val filing = services.filing

    /** Null while the library is being read. */
    val state = combine(filing.folders, services.library.items, store.outputs, store.originals) { folders, items, outputs, originals ->
        val chosen = outputs.of(kind)
        val elsewhere = (folders.others + listOfNotNull(folders.screenshots) + folders.toSort + folders.small).filter { canReceive(it.path) }
        // A folder that the person no longer follows, or has emptied, must still show as the chosen one.
        val lost = chosen?.takeIf { path -> (folders.mine + elsewhere).none { sameFolder(it.path, path) } }?.let { Folder(it, emptyList(), 0) }
        OutputState(chosen, folders.mine.filter { canReceive(it.path) }, listOfNotNull(lost) + elsewhere, originals, items.any { it.kind == kind && belongsToAnApp(it.folder) })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun choose(folder: String?) { viewModelScope.launch { save(folder) } }
    fun create(name: String) { viewModelScope.launch { filing.create(name)?.let { save(it) } } }
    private suspend fun save(folder: String?) = store.setOutputs(store.outputs.first().with(kind, folder))
}

/** One tile for photos, one for videos: both answers show without opening anything. */
@Composable
internal fun OutputFolders(outputs: Outputs, only: MediaKind?, onOpen: (MediaKind) -> Unit, modifier: Modifier) = Column(
    modifier.padding(bottom = 12.dp).fillMaxWidth().pane(corner = 24.dp).padding(10.dp, 12.dp, 10.dp, 10.dp), Arrangement.spacedBy(8.dp),
) {
    Text(stringResource(R.string.output), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.titleMedium)
    Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        for (kind in MediaKind.entries) if (only == null || only == kind) {
            val folder = outputs.of(kind)
            Surface({ onOpen(kind) }, Modifier.weight(1f).fillMaxHeight().springy(), color = Glass.Evening.tile, contentColor = Glass.Evening.text, shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.heightIn(min = 56.dp).padding(12.dp, 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Icon(painterResource(if (kind == MediaKind.Video) R.drawable.ic_video else R.drawable.ic_photo), null, Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (kind == MediaKind.Video) R.string.preset_videos else R.string.preset_photos), style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (folder == null) stringResource(R.string.output_same) else folderLabel(folder), color = if (folder == null) Glass.Evening.softText else Palette.Lamp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

/** Where the lighter files of one [kind] go. A touch is enough: the choice is saved at once. */
@Composable
fun OutputScreen(
    kind: MediaKind, state: OutputState?, onChoose: (String?) -> Unit, onCreate: (String) -> Unit, onBack: () -> Unit,
) {
    if (state == null) return BlurredRoom { Loading() }
    val chosen = state.chosen
    val video = kind == MediaKind.Video
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) NewFolderDialog(onCreate) { naming = false }
    EveningScreen(stringResource(if (video) R.string.output_title_videos else R.string.output_title_photos), onBack, bottom = { if (chosen != null) Consequences(video, state, chosen) }) {
        Column(Modifier.selectableGroup(), Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().pane().padding(10.dp)) {
                Place(R.drawable.ic_folder, stringResource(R.string.output_same), stringResource(if (video) R.string.output_same_videos else R.string.output_same_photos), chosen == null, tag = true) { onChoose(null) }
            }
            Section(R.string.folders_title) {
                for (folder in state.mine) Place(folder, chosen, onChoose)
                Surface({ naming = true }, Modifier.fillMaxWidth().springy(), color = Color.Transparent, contentColor = Palette.Lamp, shape = placeShape) {
                    Row(Modifier.heightIn(min = 56.dp).padding(14.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_plus), null)
                        Text(stringResource(R.string.new_folder), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            if (state.others.isNotEmpty()) Section(R.string.folders_others) { for (folder in state.others) Place(folder, chosen, onChoose) }
        }
    }
}

/** What the choice does to the files, always in sight. */
@Composable
private fun Consequences(video: Boolean, state: OutputState, chosen: String) = Column(Modifier.fillMaxWidth().pane(corner = 24.dp).padding(16.dp, 12.dp), Arrangement.spacedBy(6.dp)) {
    val copies = state.originals == Originals.Keep
    Text(stringResource(if (copies) R.string.output_copies else if (video) R.string.output_all_videos else R.string.output_all_photos), style = MaterialTheme.typography.bodyMedium)
    if (!copies && state.fromApps) Text(stringResource(R.string.output_apps), style = MaterialTheme.typography.bodyMedium)
    // Everyone who saves photos already saves those of the camera.
    if (!isCamera(chosen)) Text(stringResource(R.string.output_backup), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
}

private val placeShape = RoundedCornerShape(20.dp)

@Composable
private fun Section(@StringRes title: Int, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().pane().padding(10.dp, 12.dp, 10.dp, 10.dp), Arrangement.spacedBy(8.dp)) {
    Text(stringResource(title), Modifier.padding(6.dp, 2.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    content()
}

@Composable
private fun Place(folder: Folder, chosen: String?, onChoose: (String?) -> Unit) = Place(
    R.drawable.ic_folder, folderLabel(folder.path), plural(R.plurals.home_items, folder.items.size), chosen != null && sameFolder(chosen, folder.path),
) { onChoose(folder.path) }

@Composable
private fun Place(icon: Int, name: String, detail: String, chosen: Boolean, tag: Boolean = false, onChoose: () -> Unit) = Row(
    Modifier.fillMaxWidth().springy().clip(placeShape).background(Glass.Evening.tile)
        .border(3.dp, if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent, placeShape)
        .selectable(chosen, role = Role.RadioButton, onClick = onChoose).heightIn(min = 60.dp).padding(14.dp, 10.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Icon(painterResource(icon), null)
    Column(Modifier.weight(1f)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            if (tag) Tag(R.string.preset_optimal_tag)
        }
        Text(detail, color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
    }
}
