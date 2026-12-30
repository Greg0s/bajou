package fr.bajou.app.ui.choose

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Celebrate
import fr.bajou.app.ui.Check
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.MediaPicture
import fr.bajou.app.ui.RoomBackground
import fr.bajou.app.ui.Scenes
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.Steps
import fr.bajou.app.ui.glass
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.springy
import fr.bajou.core.choose.Box as Area
import fr.bajou.core.choose.FaceDetector
import fr.bajou.core.choose.Person
import fr.bajou.core.choose.Series
import fr.bajou.core.media.MediaItem

@Composable
fun ChooseScreen(
    state: ChooseState, onToggle: (Int) -> Unit, onConfirm: (Pick) -> Unit, onLater: (Series) -> Unit, onUndo: () -> Unit,
    onBack: () -> Unit, onReview: () -> Unit,
) = EveningTheme {
    Scenes(state, key = { it is ChooseState.Finished }) { if (it is ChooseState.Finished) Finished(it, onUndo, onBack, onReview) else Step(it, onToggle, onConfirm, onLater, onUndo, onBack) }
}

@Composable
private fun Step(
    state: ChooseState, onToggle: (Int) -> Unit, onConfirm: (Pick) -> Unit, onLater: (Series) -> Unit, onUndo: () -> Unit, onBack: () -> Unit,
) {
    BlurredRoom {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            val choosing = state as? ChooseState.Choosing
            ScreenHeader(stringResource(R.string.choose_title), onBack) {
                if (choosing != null) Text(
                    stringResource(R.string.choose_position, choosing.position, choosing.total), Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (choosing == null) Loading() else {
                // Each series starts at the top, with its unchanged faces folded.
                Steps(choosing, Modifier.weight(1f).fillMaxWidth(), key = { it.pick.series.keys to (it.people == null) }) {
                    if (it.people == null) Comparing() else Comparison(it.pick, it.people, onToggle)
                }
                Decide(choosing, onConfirm, onLater, onUndo)
            }
        }
    }
}

@Composable
private fun Comparing() = Column(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    CircularProgressIndicator()
    Text(stringResource(R.string.choose_comparing), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Decide(state: ChooseState.Choosing, onConfirm: (Pick) -> Unit, onLater: (Series) -> Unit, onUndo: () -> Unit) =
    Column(Modifier.padding(16.dp, 8.dp)) {
        val pick = state.pick
        val kept = pick.kept.size
        val total = pick.series.photos.size
        MainButton(
            when {
                !pick.touched -> stringResource(R.string.choose_none_yet)
                kept == 0 -> stringResource(R.string.choose_discard_all)
                kept == total -> stringResource(R.string.choose_keep_all)
                else -> stringResource(R.string.choose_confirm, kept, total - kept)
            },
            enabled = pick.touched && state.people != null,
        ) { onConfirm(pick) }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            QuietButton(stringResource(R.string.undo), enabled = state.canUndo, onClick = onUndo)
            QuietButton(stringResource(R.string.choose_later)) { onLater(pick.series) }
        }
    }

@Composable
private fun QuietButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, modifier.heightIn(min = 48.dp).springy(enabled), enabled, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(label) }

@Composable
private fun Comparison(pick: Pick, people: List<Person>, onToggle: (Int) -> Unit) {
    var whole by remember { mutableStateOf<Int?>(null) }
    val shape = RoundedCornerShape(32.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp, 4.dp)) {
        Column(Modifier.fillMaxWidth().clip(shape).background(Glass.Evening.pane).border(1.dp, Glass.Evening.edge, shape)) {
            if (people.size > 1) Group(pick, people, onToggle) { whole = it } else Grid(pick, people.singleOrNull(), onToggle) { whole = it }
        }
    }
    whole?.let { index -> WholePhoto(pick.series.photos[index], index) { whole = null } }
}

/** One face, or none: a large view of each photo, side by side. */
@Composable
private fun Grid(pick: Pick, person: Person?, onToggle: (Int) -> Unit, onHold: (Int) -> Unit) = Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
    val photos = pick.series.photos
    Text(
        stringResource(if (person != null) R.string.choose_one_face else R.string.choose_no_face, photos.size),
        style = MaterialTheme.typography.bodyLarge,
    )
    val rows = if (photos.size <= 4) photos.indices.chunked(2) else listOf(listOf(0, 1)) + (2 until photos.size).chunked(3)
    for (row in rows) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        for (index in row) {
            val item = photos[index]
            val area = person?.closeUps?.get(index)
            GridPhoto(index, item.key in pick.kept, dimmed = pick.kept.isNotEmpty(), onToggle, onHold) {
                if (area == null) MediaPicture(item, 512, Modifier.fillMaxSize().clearAndSetSemantics {}, crop = person != null)
                else CloseUp(closeUps(item, listOf(area))?.first(), Modifier.fillMaxSize())
            }
        }
        // A row that is not full keeps the size of the others.
        repeat((if (row.first() == 0 || photos.size <= 4) 2 else 3) - row.size) { Box(Modifier.weight(1f)) }
    }
    if (person != null) Text(stringResource(R.string.choose_hold), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun RowScope.GridPhoto(
    index: Int, kept: Boolean, dimmed: Boolean, onToggle: (Int) -> Unit, onHold: (Int) -> Unit, picture: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    val opacity by animateFloatAsState(if (kept || !dimmed) 1f else 0.6f)
    Box(
        Modifier.weight(1f).aspectRatio(1f).springy(to = 0.94f).clip(shape).background(Glass.Evening.tile).photoChoice(index, kept, onToggle, onHold)
            .border(if (kept) 4.dp else 1.dp, if (kept) MaterialTheme.colorScheme.primary else Glass.Evening.edge, shape),
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = opacity }, content = picture)
        // Drawn again above the picture, which would hide it.
        if (kept) Box(Modifier.fillMaxSize().border(4.dp, MaterialTheme.colorScheme.primary, shape))
        Check(kept, Modifier.align(Alignment.TopEnd).padding(12.dp))
    }
}

/** Several people: the whole photo on top, then one row per person and one column per photo. */
@Composable
private fun Group(pick: Pick, people: List<Person>, onToggle: (Int) -> Unit, onHold: (Int) -> Unit) = Column(Modifier.padding(8.dp)) {
    val photos = pick.series.photos
    val changing = people.filter { it.changes }
    val still = people - changing.toSet()
    var open by remember { mutableStateOf(false) }
    val rows = when {
        changing.isEmpty() -> people
        open -> changing + still
        else -> changing
    }
    Box(Modifier.fillMaxWidth().height(232.dp).clip(RoundedCornerShape(24.dp)).background(Glass.Evening.tile)) {
        MediaPicture(photos[pick.shown], FaceDetector.READ_SIDE, Modifier.fillMaxSize())
        Text(
            stringResource(R.string.choose_whole_label, pick.shown + 1),
            Modifier.padding(12.dp).background(Color(0xCC231C47), CircleShape).padding(12.dp, 6.dp), style = MaterialTheme.typography.titleSmall,
        )
    }
    Text(
        when {
            changing.isEmpty() -> stringResource(R.string.choose_nobody_changes, photos.size)
            still.isEmpty() -> stringResource(R.string.choose_everyone_changes)
            else -> pluralSomeChange(changing.size, people.size, photos.size)
        },
        Modifier.padding(8.dp, 12.dp), style = MaterialTheme.typography.bodyLarge,
    )
    BoxWithConstraints {
        val gap = 6.dp
        // Beyond four photos the columns scroll, and the last one is cut to show that there are more.
        val column = if (photos.size <= 4) ((maxWidth - gap * (photos.size - 1)) / photos.size).coerceAtMost(120.dp) else 78.dp
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
            for ((index, item) in photos.withIndex()) FaceColumn(index, item, rows.map { it.closeUps[index] }, item.key in pick.kept, Modifier.width(column), onToggle, onHold)
        }
    }
    if (changing.isNotEmpty() && still.isNotEmpty()) TextButton(
        { open = !open }, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
    ) { Text(plural(if (open) R.plurals.choose_fold else R.plurals.choose_unfold, still.size), textAlign = TextAlign.Center, textDecoration = TextDecoration.Underline) }
}

@Composable
private fun pluralSomeChange(changing: Int, people: Int, photos: Int) =
    pluralStringResource(R.plurals.choose_some_change, changing, changing.toString(), people, photos)

@Composable
private fun FaceColumn(
    index: Int, item: MediaItem, faces: List<Area?>, kept: Boolean, modifier: Modifier, onToggle: (Int) -> Unit, onHold: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val frame by animateColorAsState(if (kept) MaterialTheme.colorScheme.primary else Color.Transparent)
    val pictures = closeUps(item, faces.filterNotNull())
    Column(
        modifier.springy(to = 0.94f).clip(shape).background(if (kept) Color(0x38FFD48A) else Color.Transparent).border(3.dp, frame, shape)
            .photoChoice(index, kept, onToggle, onHold).padding(6.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        var found = 0
        for (face in faces) CloseUp(
            if (face == null) null else pictures?.getOrNull(found++),
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(Glass.Evening.tile),
        )
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Check(kept)
            if (!kept) Text("${index + 1}", style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Touching keeps the photo or not, holding shows it whole. */
@Composable
private fun Modifier.photoChoice(index: Int, kept: Boolean, onToggle: (Int) -> Unit, onHold: (Int) -> Unit): Modifier {
    val name = stringResource(R.string.choose_photo, index + 1)
    val haptics = LocalHapticFeedback.current
    return combinedClickable(
        onLongClickLabel = stringResource(R.string.choose_whole_photo),
        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onHold(index) },
    ) { onToggle(index) }.semantics(mergeDescendants = true) {
        contentDescription = name
        role = Role.Checkbox
        toggleableState = ToggleableState(kept)
    }
}

/** Null until the photo is read. All its faces come together, because reading it is the slow part. */
@Composable
private fun closeUps(item: MediaItem, areas: List<Area>): List<Bitmap?>? {
    val images = LocalMediaImages.current
    val pictures by produceState<List<Bitmap?>?>(null, item.id, item.sizeBytes, areas) { value = images.closeUps(item, areas) }
    return pictures
}

@Composable
private fun CloseUp(picture: Bitmap?, modifier: Modifier) = Box(modifier) {
    if (picture != null) Image(picture.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

@Composable
private fun WholePhoto(item: MediaItem, index: Int, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
    Column(
        Modifier.fillMaxSize().background(Color.Black).clickable(onClickLabel = stringResource(R.string.choose_close), onClick = onClose).safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MediaPicture(item, 2048, Modifier.weight(1f).fillMaxWidth())
        Text(stringResource(R.string.choose_photo, index + 1), Modifier.padding(16.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Finished(state: ChooseState.Finished, onUndo: () -> Unit, onBack: () -> Unit, onReview: () -> Unit) {
    val decided = state.kept + state.discarded > 0
    RoomBackground(state.room, state.wall) { haze ->
        Celebrate(decided)
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            ScreenHeader("", onBack) { QuietButton(stringResource(R.string.undo), enabled = state.canUndo, onClick = onUndo) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState(), reverseScrolling = true).padding(12.dp), Arrangement.Bottom) {
                Column(Modifier.fillMaxWidth().glass(Glass.Evening, RoundedCornerShape(32.dp), haze).padding(20.dp), Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(if (decided) R.string.choose_finished else if (state.later > 0) R.string.choose_later else R.string.choose_nothing),
                        Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge,
                    )
                    if (!decided && state.later == 0) Text(stringResource(R.string.choose_nothing_detail), style = MaterialTheme.typography.bodyLarge)
                    if (state.later > 0) Text(plural(R.plurals.choose_left_for_later, state.later), style = MaterialTheme.typography.bodyLarge)
                    if (state.kept > 0) Text(plural(R.plurals.sort_kept, state.kept), style = MaterialTheme.typography.bodyLarge)
                    if (state.discarded > 0) {
                        Text(plural(R.plurals.sort_discarded, state.discarded), style = MaterialTheme.typography.bodyLarge)
                        MainButton(stringResource(R.string.sort_review), Modifier.padding(top = 16.dp), onClick = onReview)
                        QuietButton(stringResource(R.string.done), Modifier.fillMaxWidth(), onClick = onBack)
                    } else MainButton(stringResource(R.string.done), Modifier.padding(top = 16.dp), onClick = onBack)
                }
            }
        }
    }
}
