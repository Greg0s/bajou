package fr.bajou.app.ui.compress

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.Motion
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.PressableTile
import fr.bajou.app.ui.QuietButton
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.SelectableTile
import fr.bajou.app.ui.folders.folderLabel
import fr.bajou.app.ui.formatMonth
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.plural
import fr.bajou.core.compress.Lightening
import fr.bajou.core.compress.PickGroup
import fr.bajou.core.compress.PickOrder
import fr.bajou.core.compress.pickGroups
import fr.bajou.core.media.MediaKind
import java.time.ZoneId

/**
 * The files to compress, among those that would get lighter. A library holds thousands of them: groups stay folded,
 * and one tap takes a whole month or folder.
 */
@Composable
fun PickScreen(
    files: List<Lightening>, picked: Set<Long>, leftAlone: Int, dropped: Int, onPick: (Set<Long>) -> Unit, onNever: () -> Unit, onUndoNever: () -> Unit, onBringBack: () -> Unit,
    onBack: () -> Unit, onDone: () -> Unit,
) = BlurredRoom {
    var order by rememberSaveable { mutableStateOf(PickOrder.Month) }
    var kind by rememberSaveable { mutableStateOf<MediaKind?>(null) }
    var open by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val groups = remember(files, order, kind) { pickGroups(files, order, kind, ZoneId.systemDefault()) }
    val gain = remember(files, picked) { files.sumOf { if (it.item.id in picked) it.gain else 0 } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenHeader(stringResource(R.string.pick_title), onBack) {
            val shown = remember(groups) { groups.flatMap { group -> group.files.map { it.item.id } } }
            val all = shown.isNotEmpty() && shown.all { it in picked }
            PlainButton(stringResource(if (all) R.string.pick_none else R.string.pick_all)) { onPick(if (all) picked - shown.toSet() else picked + shown) }
        }
        Column(Modifier.padding(horizontal = 12.dp)) {
            Segments(
                stringResource(R.string.pick_kind),
                listOf(null to stringResource(R.string.pick_kind_all), MediaKind.Photo to stringResource(R.string.preset_photos), MediaKind.Video to stringResource(R.string.preset_videos)),
                kind, showLabel = false,
            ) { kind = it }
            Segments(
                stringResource(R.string.pick_order),
                listOf(PickOrder.Month to stringResource(R.string.pick_by_month), PickOrder.Folder to stringResource(R.string.pick_by_folder), PickOrder.Heaviest to stringResource(R.string.pick_heaviest)),
                order, showLabel = false,
            ) { order = it }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (group in groups) {
                val single = order == PickOrder.Heaviest
                val unfolded = single || group.key in open
                if (!single) item(group.key, span = { GridItemSpan(maxLineSpan) }) {
                    GroupRow(
                        group, picked, unfolded, onFold = { open = if (unfolded) open - group.key else open + group.key },
                        onPick = { all -> group.files.map { it.item.id }.let { onPick(if (all) picked + it else picked - it.toSet()) } },
                    )
                }
                if (unfolded) items(group.files, key = { it.item.id }) { file ->
                    val id = file.item.id
                    Box {
                        SelectableTile(file.item, id in picked) { onPick(if (id in picked) picked - id else picked + id) }
                        Text(
                            stringResource(R.string.pick_gain, formatSize(file.gain)),
                            Modifier.align(Alignment.BottomStart).padding(8.dp).background(Palette.Ink.copy(alpha = 0.72f), CircleShape).padding(8.dp, 2.dp),
                            color = Glass.Evening.text, style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(if (groups.isEmpty()) R.string.compress_nothing else R.string.pick_hint), Modifier.padding(8.dp, 12.dp),
                    color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (leftAlone > 0 && dropped == 0) item(span = { GridItemSpan(maxLineSpan) }) { QuietButton(plural(R.plurals.pick_bring_back, leftAlone), onClick = onBringBack) }
        }
        Column(Modifier.padding(12.dp, 8.dp, 12.dp, if (picked.isEmpty()) 12.dp else 4.dp), Arrangement.spacedBy(4.dp)) {
            if (dropped > 0) Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(plural(R.plurals.pick_dropped, dropped), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                PlainButton(stringResource(R.string.undo), onClick = onUndoNever)
            }
            MainButton(
                if (picked.isEmpty()) stringResource(R.string.pick_nothing) else plural(R.plurals.pick_keep, picked.size) + stringResource(R.string.pick_keep_gain, formatSize(gain)),
                enabled = picked.isNotEmpty(), onClick = onDone,
            )
            if (picked.isNotEmpty()) QuietButton(plural(R.plurals.pick_never, picked.size), onClick = onNever)
        }
    }
}

/** Two targets: the box takes the whole group, the rest of the row unfolds it. */
@Composable
private fun GroupRow(group: PickGroup, picked: Set<Long>, unfolded: Boolean, onFold: () -> Unit, onPick: (Boolean) -> Unit) {
    val name = group.month?.let { month -> formatMonth(month).replaceFirstChar { it.uppercase() } } ?: folderLabel(group.folder.orEmpty())
    val count = remember(group, picked) { group.files.count { it.item.id in picked } }
    val taken = when (count) { 0 -> ToggleableState.Off; group.files.size -> ToggleableState.On; else -> ToggleableState.Indeterminate }
    val turn by animateFloatAsState(if (unfolded) 90f else 0f, Motion.out(200), label = "turn")
    val folding = stringResource(if (unfolded) R.string.pick_unfolded else R.string.pick_folded)
    PressableTile(onFold, Glass.Evening, Modifier.semantics { stateDescription = folding }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            GroupBox(taken, stringResource(R.string.pick_group, name)) { onPick(taken != ToggleableState.On) }
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(
                    plural(R.plurals.compress_files, group.files.size) + " · " + stringResource(R.string.compress_tile_gain, formatSize(group.gain)),
                    color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
                )
            }
            Icon(painterResource(R.drawable.ic_next), null, Modifier.size(22.dp).rotate(turn))
        }
    }
}

@Composable
private fun GroupBox(state: ToggleableState, name: String, onClick: () -> Unit) = Box(
    Modifier.size(60.dp).clip(RoundedCornerShape(24.dp)).triStateToggleable(state, role = Role.Checkbox, onClick = onClick).semantics { contentDescription = name },
    Alignment.Center,
) {
    val on = state != ToggleableState.Off
    val color = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(28.dp).background(if (on) color else color.copy(alpha = 0f), CircleShape).border(2.dp, if (on) color else Glass.Evening.softText, CircleShape),
        Alignment.Center,
    ) {
        if (on) Icon(painterResource(if (state == ToggleableState.On) R.drawable.ic_check else R.drawable.ic_minus), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}
