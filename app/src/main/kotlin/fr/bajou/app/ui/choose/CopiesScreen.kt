package fr.bajou.app.ui.choose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Check
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.LargeButton
import fr.bajou.app.ui.LargeView
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.MediaPicture
import fr.bajou.app.ui.Motion
import fr.bajou.app.ui.OverPhoto
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.ProgressBar
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.compress.pane
import fr.bajou.app.ui.folders.folderLabel
import fr.bajou.app.ui.formatCount
import fr.bajou.app.ui.formatDate
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.springy
import fr.bajou.core.copies.CopyChoice
import fr.bajou.core.folders.belongsToAnApp
import fr.bajou.core.folders.sameFolder
import fr.bajou.core.media.MediaItem

/** [onToggle] keeps a copy or not. */
@Composable
fun CopiesScreen(state: CopiesState?, onToggle: (CopyChoice, MediaItem) -> Unit, onConfirm: () -> Unit, onSeries: () -> Unit, onBack: () -> Unit) = EveningTheme {
    var large by remember { mutableStateOf<MediaItem?>(null) }
    BlurredRoom {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            ScreenHeader(stringResource(R.string.copies_title), onBack)
            if (state == null) return@Column Loading()
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "summary") { Summary(state) }
                if (state.series > 0) item(key = "series") { SeriesLine(state.series, onSeries) }
                items(state.choices, key = { it.group.fingerprint.hex }) { choice -> Group(choice, enabled = state.compared == null, Modifier.animateItem(), { large = it }) { onToggle(choice, it) } }
            }
            if (state.choices.isNotEmpty()) Bottom(state, onConfirm)
        }
        // Every copy shows, with its name: nobody has to take the word of the app for it.
        val choice = state?.choices?.firstOrNull { choice -> choice.group.items.any { it.key == large?.key } }
        val files = choice?.group?.items.orEmpty()
        LargeView(
            files, files.indexOfFirst { it.key == large?.key }, onPage = { large = files.getOrNull(it) }, onClose = { large = null },
            label = { stringResource(R.string.copies_large_label, it.name, folderPath(it.folder), files.indexOf(it) + 1, files.size) },
        ) { item ->
            if (choice != null && state.compared == null) {
                if (item.key in choice.kept) LargeButton(R.string.copies_kept, R.drawable.ic_check, Palette.Honey) { onToggle(choice, item) }
                else LargeButton(R.string.copies_keep_this, R.drawable.ic_plus, Color.White) { onToggle(choice, item) }
            }
        }
    }
}

@Composable
private fun Summary(state: CopiesState) = Column(Modifier.fillMaxWidth().padding(8.dp, 4.dp, 8.dp, 8.dp), Arrangement.spacedBy(4.dp)) {
    val different = state.settled?.different ?: 0
    if (state.choices.isEmpty()) return@Column Text(
        if (different > 0) plural(R.plurals.copies_different, different) else stringResource(R.string.copies_searching), style = MaterialTheme.typography.bodyLarge,
    )
    Text(stringResource(R.string.copies_size, formatSize(state.choices.sumOf { it.group.extraBytes })), style = MaterialTheme.typography.headlineLarge)
    Text(plural(R.plurals.copies_help, state.choices.sumOf { it.group.items.size - 1 }), style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(R.string.copies_before), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
    if (state.leaving.any { belongsToAnApp(it.folder) }) Text(stringResource(R.string.copies_app_warning), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
    if (state.searching) Text(stringResource(R.string.copies_searching), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SeriesLine(series: Int, onSeries: () -> Unit) =
    Surface(onSeries, Modifier.fillMaxWidth().springy(), color = Glass.Evening.tile, contentColor = Glass.Evening.text, shape = RoundedCornerShape(24.dp)) {
        Row(Modifier.heightIn(min = 60.dp).padding(16.dp, 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_choose), null)
            Column(Modifier.weight(1f)) {
                Text(plural(R.plurals.copies_series, series), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.copies_series_detail), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(painterResource(R.drawable.ic_next), null, Modifier.size(20.dp))
        }
    }

@Composable
private fun Group(choice: CopyChoice, enabled: Boolean, modifier: Modifier, onOpen: (MediaItem) -> Unit, onToggle: (MediaItem) -> Unit) {
    val items = choice.group.items
    Row(modifier.fillMaxWidth().pane(corner = 24.dp).padding(10.dp), Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(92.dp).springy().clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = stringResource(R.string.grid_enlarge)) { onOpen(items.first()) }) {
            MediaPicture(items.first(), 320, Modifier.fillMaxSize(), crop = true, placeholder = Glass.Evening.tile)
            Icon(painterResource(R.drawable.ic_enlarge), null, Modifier.align(Alignment.BottomEnd).padding(6.dp).background(OverPhoto, CircleShape).padding(5.dp).size(14.dp), tint = Color.White)
        }
        Column(Modifier.weight(1f)) {
            Text(
                "${formatDate(items.first().takenAt)} · ${formatSize(items.first().sizeBytes)}", Modifier.padding(4.dp, 2.dp, 4.dp, 0.dp),
                color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
            )
            for (item in items) {
                // Two copies in the same folder only differ by their name.
                val twins = items.count { sameFolder(it.folder, item.folder) } > 1
                Place(if (twins) item.name else folderLabel(item.folder), item.folder, item.key in choice.kept, enabled) { onToggle(item) }
            }
        }
    }
}

private fun folderPath(folder: String) = folder.trim('/').replace("/", " › ")

/** The path always shows: two folders can have the same name. */
@Composable
private fun Place(name: String, folder: String, kept: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val state = stringResource(if (kept) R.string.copies_kept else R.string.copies_leaves)
    val strength by animateFloatAsState(if (kept) 1f else 0.65f, Motion.out(), label = "kept")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(kept, enabled, Role.Checkbox) { onToggle() }
            .semantics { stateDescription = state }.heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 4.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).graphicsLayer { alpha = strength }) {
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(14.dp), tint = Glass.Evening.softText)
                // The end of a long path says the most.
                Text(
                    folderPath(folder), color = Glass.Evening.softText, maxLines = 1, overflow = TextOverflow.StartEllipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Text(state, color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
        Check(kept, size = 24.dp)
    }
}

@Composable
private fun Bottom(state: CopiesState, onConfirm: () -> Unit) = Column(Modifier.padding(16.dp, 8.dp, 16.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
    val count = state.leaving.size
    if (state.compared != null) {
        Text(
            stringResource(R.string.copies_comparing, formatCount(state.compared), formatCount(count)), Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
        )
        return@Column ProgressBar(state.compared.toFloat() / count.coerceAtLeast(1), Glass.Evening, Modifier.fillMaxWidth())
    }
    MainButton(
        if (count == 0) stringResource(R.string.copies_keep_all)
        else pluralStringResource(R.plurals.copies_discard, count, formatCount(count), formatSize(state.leavingBytes)),
        enabled = !state.searching, onClick = onConfirm,
    )
}
