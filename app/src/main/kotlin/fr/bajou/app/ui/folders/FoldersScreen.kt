package fr.bajou.app.ui.folders

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.MediaPicture
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.formatCount
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.rememberOpening
import fr.bajou.app.ui.rises
import fr.bajou.app.ui.springy
import fr.bajou.core.folders.Filing
import fr.bajou.core.folders.Folder
import fr.bajou.core.folders.Folders
import fr.bajou.core.folders.Move
import fr.bajou.core.folders.folderName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A folder whose files have just gone to the trash. */
data class DeletedFolder(val name: String, val trashed: Int)

class FoldersViewModel(private val filing: Filing) : ViewModel() {
    /** Null until the library has been read. */
    val folders = filing.folders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val mover = MoveRunner(filing, viewModelScope)

    /** Said once, until the person opens something else. */
    val deleted = MutableStateFlow<DeletedFolder?>(null)

    fun create(name: String) { viewModelScope.launch { filing.create(name) } }
}

private val tileShape = RoundedCornerShape(20.dp)

@Composable
fun FoldersScreen(
    folders: Folders?, move: MoveState, onOpen: (place: String) -> Unit, onCreate: (String) -> Unit, onMove: (List<Move>) -> Unit, onBack: () -> Unit,
    deleted: DeletedFolder? = null,
) = BlurredRoom {
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) NewFolderDialog(onCreate) { naming = false }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenHeader(stringResource(R.string.folders_title), onBack)
        if (folders == null) return@Column Loading()
        val opening = rememberOpening()
        CompositionLocalProvider(LocalContentColor provides Glass.Day.text) {
            val scroll = rememberScrollState()
            LaunchedEffect(deleted) { if (deleted != null) scroll.animateScrollTo(0) }
            Column(Modifier.verticalScroll(scroll).padding(12.dp), Arrangement.spacedBy(12.dp)) {
                if (deleted != null) Column(Modifier.fillMaxWidth().pane().padding(16.dp), Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.folder_deleted, deleted.name), style = MaterialTheme.typography.titleMedium)
                    Text(plural(R.plurals.review_trashed, deleted.trashed), style = MaterialTheme.typography.bodyLarge)
                }
                if (folders.planned.isNotEmpty() || move != MoveState.Idle) Planned(folders.planned, move, onMove, Modifier.rises(opening))
                Mine(folders.mine, onOpen, Modifier.rises(opening, 1)) { naming = true }
                ToOrder(folders, onOpen, Modifier.rises(opening, 2))
                if (folders.others.isNotEmpty()) Section(R.string.folders_others, Modifier.rises(opening, 3)) {
                    for (folder in folders.others) Line(R.drawable.ic_folder, folderLabel(folder.path), plural(R.plurals.home_items, folder.items.size)) { onOpen(folder.path) }
                }
            }
        }
    }
}

@Composable
private fun Planned(planned: List<Move>, move: MoveState, onMove: (List<Move>) -> Unit, modifier: Modifier) =
    Column(modifier.fillMaxWidth().pane().padding(16.dp), Arrangement.spacedBy(12.dp)) {
        MoveProgress(move)
        if (planned.isEmpty() || move is MoveState.Moving) return@Column
        Text(plural(R.plurals.planned_title, planned.size), style = MaterialTheme.typography.titleMedium)
        val counts = planned.groupingBy { folderName(it.folder) }.eachCount().toSortedMap(String.CASE_INSENSITIVE_ORDER)
        Column { for ((name, count) in counts) Text(stringResource(R.string.planned_folder, name, formatCount(count)), style = MaterialTheme.typography.bodyLarge) }
        MainButton(plural(R.plurals.planned_move, planned.size)) { onMove(planned) }
    }

@Composable
private fun Mine(mine: List<Folder>, onOpen: (String) -> Unit, modifier: Modifier, onNew: () -> Unit) = Column(modifier.fillMaxWidth().pane().padding(12.dp), Arrangement.spacedBy(10.dp)) {
    if (mine.isEmpty()) Text(stringResource(R.string.folders_empty), Modifier.padding(6.dp), style = MaterialTheme.typography.bodyLarge)
    // Null stands for the "new folder" tile, always last.
    for (pair in (mine + null).chunked(2)) Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
        for (folder in pair) {
            val size = Modifier.weight(1f).fillMaxHeight()
            if (folder == null) NewFolderTile(size, onNew) else FolderTile(folder, size) { onOpen(folder.path) }
        }
        if (pair.size == 1 && mine.isNotEmpty()) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun FolderTile(folder: Folder, modifier: Modifier, onOpen: () -> Unit) = Surface(onOpen, modifier.springy(), color = Glass.Day.tile, contentColor = Glass.Day.text, shape = tileShape) {
    Column(Modifier.padding(8.dp, 8.dp, 8.dp, 12.dp), Arrangement.spacedBy(10.dp)) {
        Collage(folder)
        Column(Modifier.padding(horizontal = 6.dp)) {
            Text(folder.name, style = MaterialTheme.typography.titleMedium)
            Text(plural(R.plurals.home_items, folder.items.size), color = Glass.Day.softText, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The latest files, one large and two small. Decorative: the name and the count say it all. */
@Composable
private fun Collage(folder: Folder) = Row(
    Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(14.dp)).clearAndSetSemantics {}, Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
) {
    val latest = folder.items.take(3)
    if (latest.isEmpty()) return@Row Icon(painterResource(R.drawable.ic_folder), null, Modifier.weight(1f).size(40.dp), tint = Glass.Day.softText)
    MediaPicture(latest[0], 320, Modifier.weight(2f).fillMaxHeight(), crop = true, placeholder = Glass.Day.tile)
    if (latest.size > 1) Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        for (item in latest.drop(1)) MediaPicture(item, 320, Modifier.weight(1f).fillMaxWidth(), crop = true, placeholder = Glass.Day.tile)
    }
}

@Composable
private fun NewFolderTile(modifier: Modifier, onNew: () -> Unit) {
    val line = Glass.Day.softText.copy(alpha = 0.6f)
    Box(
        modifier.springy().heightIn(min = 64.dp).clip(tileShape).clickable(role = Role.Button, onClick = onNew).drawBehind {
            val width = 2.dp.toPx()
            drawRoundRect(line, cornerRadius = CornerRadius(20.dp.toPx()), style = Stroke(width * 2, pathEffect = PathEffect.dashPathEffect(floatArrayOf(width * 3, width * 3))))
        }.padding(12.dp),
        Alignment.Center,
    ) { Text(stringResource(R.string.new_folder), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun ToOrder(folders: Folders, onOpen: (String) -> Unit, modifier: Modifier) {
    val screenshots = folders.screenshots
    if (folders.toSort.isEmpty() && screenshots == null && folders.small.isEmpty()) return
    Section(R.string.folders_to_order, modifier) {
        for (folder in folders.toSort) Line(R.drawable.ic_box, folderLabel(folder.path), plural(R.plurals.folders_unsorted, folder.unsorted)) { onOpen(folder.path) }
        if (screenshots != null) {
            val count = plural(R.plurals.home_items, screenshots.items.size)
            val detail = if (folders.oldScreenshots == 0) count else stringResource(R.string.folders_old_screenshots, count, formatCount(folders.oldScreenshots))
            Line(R.drawable.ic_screenshots, stringResource(R.string.lot_screenshots), detail) { onOpen(SCREENSHOTS) }
        }
        if (folders.small.isNotEmpty()) Line(
            R.drawable.ic_folder, plural(R.plurals.folders_small, folders.small.size), plural(R.plurals.folders_small_detail, folders.small.sumOf { it.items.size }),
        ) { onOpen(SMALL_FOLDERS) }
    }
}

@Composable
private fun Section(title: Int, modifier: Modifier, content: @Composable () -> Unit) = Column(modifier.fillMaxWidth().pane().padding(12.dp), Arrangement.spacedBy(8.dp)) {
    Text(stringResource(title), Modifier.padding(6.dp, 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    content()
}

@Composable
private fun Line(@DrawableRes icon: Int, title: String, detail: String, onClick: () -> Unit) =
    Surface(onClick, Modifier.fillMaxWidth().springy(), color = Glass.Day.tile, contentColor = Glass.Day.text, shape = tileShape) {
        Row(Modifier.heightIn(min = 60.dp).padding(14.dp, 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(painterResource(icon), null)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, color = Glass.Day.softText, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(painterResource(R.drawable.ic_next), null, Modifier.size(20.dp))
        }
    }
