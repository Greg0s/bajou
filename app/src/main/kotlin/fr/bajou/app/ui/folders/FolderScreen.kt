package fr.bajou.app.ui.folders

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.Motion
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.SelectableTile
import fr.bajou.app.ui.plural
import fr.bajou.core.folders.Filing
import fr.bajou.core.folders.Folder
import fr.bajou.core.folders.Move
import fr.bajou.core.folders.belongsToAnApp
import fr.bajou.core.folders.canReceive
import fr.bajou.core.folders.isCamera
import fr.bajou.core.folders.sameFolder
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.LotId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FolderState(
    val place: String,
    val items: List<MediaItem>,
    val unsorted: Int,
    /** The person's folders, where the selection can go. */
    val mine: List<Folder>,
    val selected: Set<Long> = emptySet(),
    val move: MoveState = MoveState.Idle,
) {
    val isMine = mine.any { sameFolder(it.path, place) }
    val canAdopt = !isMine && place != SCREENSHOTS && place != SMALL_FOLDERS && canReceive(place) && !isCamera(place)
    val targets = mine.filter { !sameFolder(it.path, place) }
    val warnAboutApp = items.any { belongsToAnApp(it.folder) }
    val lot = when (place) {
        SMALL_FOLDERS -> null
        SCREENSHOTS -> LotId.Screenshots
        else -> LotId.Folder(place)
    }.takeIf { unsorted > 0 }
}

class FolderViewModel(private val filing: Filing, private val place: String) : ViewModel() {
    private val selected = MutableStateFlow(emptySet<Long>())
    val mover = MoveRunner(filing, viewModelScope)

    /** Null until the library has been read. */
    val state = combine(filing.folders, selected, mover.state) { folders, selected, move ->
        val shown = when (place) {
            SCREENSHOTS -> listOfNotNull(folders.screenshots)
            SMALL_FOLDERS -> folders.small
            else -> listOfNotNull(folders.find(place))
        }
        val items = shown.flatMap { it.items }
        // A file that left is no longer selected.
        FolderState(place, items, shown.sumOf { it.unsorted }, folders.mine, items.mapNotNullTo(HashSet()) { item -> item.id.takeIf { it in selected } }, move)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggle(item: MediaItem) = selected.update { if (item.id in it) it - item.id else it + item.id }

    fun toggleAll() {
        val state = state.value ?: return
        selected.value = if (state.selected.size == state.items.size) emptySet() else state.items.mapTo(HashSet()) { it.id }
    }

    fun adopt() { viewModelScope.launch { filing.adopt(place) } }
    fun release() { viewModelScope.launch { filing.release(place) } }
    fun create(name: String) { viewModelScope.launch { filing.create(name) } }

    /** The files to ask Android about before moving the selection to [folder]. */
    fun move(folder: String): List<MediaItem> {
        val state = state.value ?: return emptyList()
        return mover.request(state.items.filter { it.id in state.selected }.map { Move(it, folder) })
    }
}

@Composable
fun FolderScreen(
    state: FolderState?, onToggle: (MediaItem) -> Unit, onToggleAll: () -> Unit, onSort: (LotId) -> Unit, onAdopt: () -> Unit, onRelease: () -> Unit,
    onCreate: (String) -> Unit, onMove: (folder: String) -> Unit, onBack: () -> Unit,
) = EveningTheme {
    BlurredRoom {
        if (state == null) return@BlurredRoom Loading()
        var choosing by rememberSaveable { mutableStateOf(false) }
        var naming by rememberSaveable { mutableStateOf(false) }
        if (choosing) ChooseFolderDialog(state.targets, onMove, onNew = { naming = true }) { choosing = false }
        // The list comes back with the new folder in it.
        if (naming) NewFolderDialog({ onCreate(it); choosing = true }) { naming = false }
        val moving = state.move is MoveState.Moving
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            val title = when (state.place) {
                SCREENSHOTS -> stringResource(R.string.lot_screenshots)
                SMALL_FOLDERS -> stringResource(R.string.folders_small_title)
                else -> folderLabel(state.place)
            }
            ScreenHeader(title, onBack) {
                if (state.items.isNotEmpty() && !moving) Action(if (state.selected.size == state.items.size) R.string.folder_select_none else R.string.folder_select_all, onToggleAll)
            }
            LazyVerticalGrid(
                GridCells.Adaptive(104.dp), Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 0.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { About(state, onSort, onAdopt, onRelease) }
                items(state.items, key = { it.id }) { item -> SelectableTile(item, item.id in state.selected) { if (!moving) onToggle(item) } }
            }
            if (state.move != MoveState.Idle) MoveProgress(state.move, Modifier.padding(16.dp, 12.dp))
            AnimatedVisibility(
                state.selected.isNotEmpty() && !moving, enter = expandVertically(Motion.out(260)) + fadeIn(Motion.out(260)), exit = shrinkVertically(Motion.out(200)) + fadeOut(Motion.out(120)),
            ) {
                MainButton(plural(R.plurals.folder_move, state.selected.size.coerceAtLeast(1)), Modifier.padding(16.dp)) { if (state.targets.isEmpty()) naming = true else choosing = true }
            }
        }
    }
}

@Composable
private fun About(state: FolderState, onSort: (LotId) -> Unit, onAdopt: () -> Unit, onRelease: () -> Unit) = Column(Modifier.padding(bottom = 8.dp)) {
    if (state.items.isNotEmpty()) Text(stringResource(R.string.folder_help), style = MaterialTheme.typography.bodyLarge)
    else if (state.isMine) Text(stringResource(R.string.folder_nothing), style = MaterialTheme.typography.bodyLarge)
    if (state.warnAboutApp) Text(stringResource(R.string.folder_app_warning), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
    FlowRow {
        state.lot?.let { Action(R.string.folder_sort) { onSort(it) } }
        if (state.canAdopt) Action(R.string.folder_adopt, onAdopt)
        if (state.isMine) Action(R.string.folder_release, onRelease)
    }
}

@Composable
private fun Action(label: Int, onClick: () -> Unit) = TextButton(
    onClick, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp, 0.dp, 20.dp, 0.dp), colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
) { Text(stringResource(label)) }
