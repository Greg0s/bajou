package fr.bajou.app.ui.choose

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.res.painterResource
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
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Celebrate
import fr.bajou.app.ui.Check
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.LargeButton
import fr.bajou.app.ui.LargeView
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.MediaPicture
import fr.bajou.app.ui.OverPhoto
import fr.bajou.app.ui.Palette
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
    val choosing = state as? ChooseState.Choosing
    var large by remember(choosing?.pick?.series?.keys) { mutableIntStateOf(-1) }
    BlurredRoom {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            ScreenHeader(stringResource(R.string.choose_title), onBack) {
                if (choosing != null) Text(
                    stringResource(R.string.choose_position, choosing.position, choosing.total), Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (choosing == null) Loading() else {
                // Each series starts at the top, with its unchanged faces folded.
                Steps(choosing, Modifier.weight(1f).fillMaxWidth(), key = { it.pick.series.keys to (it.people == null) }) {
                    if (it.people == null) Comparing() else Comparison(it.pick, it.people, onToggle) { photo -> large = photo }
                }
                Decide(choosing, onConfirm, onLater, onUndo)
            }
        }
        if (choosing != null) LargeView(choosing.pick.series.photos, large, onClose = { large = -1 }) { item ->
            val index = choosing.pick.series.photos.indexOf(item)
            if (item.key in choosing.pick.kept) LargeButton(R.string.choose_kept, R.drawable.ic_check, Palette.Honey) { onToggle(index) }
            else LargeButton(R.string.choose_keep_this, R.drawable.ic_plus, Color.White) { onToggle(index) }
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
        FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            QuietButton(stringResource(R.string.undo), enabled = state.canUndo, onClick = onUndo)
            Button(
                { onConfirm(pick.copy(kept = pick.series.keys.toSet(), touched = true)) }, Modifier.heightIn(min = 48.dp).springy(),
                colors = ButtonDefaults.buttonColors(containerColor = Glass.Evening.pane, contentColor = Color.White), border = BorderStroke(1.dp, Glass.Evening.edge),
            ) { Text(stringResource(R.string.choose_keep_all)) }
            QuietButton(stringResource(R.string.choose_later)) { onLater(pick.series) }
        }
    }

@Composable
private fun QuietButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, modifier.heightIn(min = 48.dp).springy(enabled), enabled, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(label) }

@Composable
private fun Comparison(pick: Pick, people: List<Person>, onToggle: (Int) -> Unit, onOpen: (Int) -> Unit) {
    val pages = rememberPagerState(pick.shown) { pick.series.photos.size }
    // The photo just touched shows whole too.
    LaunchedEffect(pick.shown, pick.kept) { if (pick.touched) pages.animateScrollToPage(pick.shown) }
    val shape = RoundedCornerShape(32.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp, 4.dp)) {
        Column(Modifier.fillMaxWidth().clip(shape).background(Glass.Evening.pane).border(1.dp, Glass.Evening.edge, shape)) {
            WholePhotos(pick.series.photos, pages, onOpen)
            if (people.size > 1) Group(pick, people, pages.currentPage, onToggle, onOpen) else Grid(pick, people.singleOrNull(), pages.currentPage, onToggle, onOpen)
        }
    }
}

/** Looking decides nothing: a finger slides from photo to photo, and a touch shows one as large as the screen. */
@Composable
private fun WholePhotos(photos: List<MediaItem>, pages: PagerState, onOpen: (Int) -> Unit) =
    Box(Modifier.padding(8.dp).fillMaxWidth().height(320.dp).clip(RoundedCornerShape(24.dp)).background(Glass.Evening.tile)) {
        HorizontalPager(pages, Modifier.fillMaxSize(), pageSpacing = 8.dp, key = { photos[it].id }) { page ->
            val name = stringResource(R.string.choose_whole_label, page + 1)
            MediaPicture(
                photos[page], FaceDetector.READ_SIDE,
                Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.grid_enlarge)) { onOpen(page) }.semantics { contentDescription = name },
            )
        }
        val label = Modifier.padding(12.dp).background(OverPhoto, CircleShape)
        Text(
            stringResource(R.string.choose_shown, pages.currentPage + 1, photos.size), label.padding(12.dp, 6.dp),
            color = Color.White, style = MaterialTheme.typography.titleSmall,
        )
        Icon(painterResource(R.drawable.ic_enlarge), null, label.align(Alignment.BottomEnd).padding(9.dp).size(20.dp), tint = Color.White)
    }

/** One face, or none: a close-up of each photo, side by side. */
@Composable
private fun Grid(pick: Pick, person: Person?, shown: Int, onToggle: (Int) -> Unit, onHold: (Int) -> Unit) = Column(Modifier.padding(16.dp, 4.dp, 16.dp, 16.dp), Arrangement.spacedBy(12.dp)) {
    val photos = pick.series.photos
    Text(
        stringResource(if (person != null) R.string.choose_one_face else R.string.choose_no_face, photos.size),
        style = MaterialTheme.typography.bodyLarge,
    )
    val columns = if (photos.size == 2 || photos.size == 4) 2 else 3
    for (row in photos.indices.chunked(columns)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        for (index in row) {
            val item = photos[index]
            val area = person?.closeUps?.get(index)
            GridPhoto(index, item.key in pick.kept, dimmed = pick.kept.isNotEmpty(), index == shown, onToggle, onHold) {
                if (area == null) MediaPicture(item, 512, Modifier.fillMaxSize().clearAndSetSemantics {}, crop = person != null)
                else CloseUp(closeUps(item, listOf(area))?.first(), Modifier.fillMaxSize())
            }
        }
        // A row that is not full keeps the size of the others.
        repeat(columns - row.size) { Box(Modifier.weight(1f)) }
    }
}

@Composable
private fun RowScope.GridPhoto(
    index: Int, kept: Boolean, dimmed: Boolean, shown: Boolean, onToggle: (Int) -> Unit, onHold: (Int) -> Unit, picture: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    val opacity by animateFloatAsState(if (kept || !dimmed) 1f else 0.6f)
    Box(
        Modifier.weight(1f).aspectRatio(1f).springy().clip(shape).background(Glass.Evening.tile).photoChoice(index, kept, onToggle, onHold)
            .border(1.dp, Glass.Evening.edge, shape),
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = opacity }, content = picture)
        // Drawn again above the picture, which would hide it.
        if (kept || shown) Box(Modifier.fillMaxSize().border(if (kept) 4.dp else 2.dp, if (kept) MaterialTheme.colorScheme.primary else Color.White, shape))
        Text(
            "${index + 1}", Modifier.align(Alignment.BottomStart).padding(8.dp).background(OverPhoto, CircleShape).padding(9.dp, 2.dp),
            color = Color.White, style = MaterialTheme.typography.titleSmall,
        )
        Check(kept, Modifier.align(Alignment.TopEnd).padding(12.dp))
    }
}

/** Several people: one row per person and one column per photo. */
@Composable
private fun Group(pick: Pick, people: List<Person>, shown: Int, onToggle: (Int) -> Unit, onHold: (Int) -> Unit) = Column(Modifier.padding(8.dp, 0.dp, 8.dp, 8.dp)) {
    val photos = pick.series.photos
    val changing = people.filter { it.changes }
    val still = people - changing.toSet()
    var open by remember { mutableStateOf(false) }
    val rows = when {
        changing.isEmpty() -> people
        open -> changing + still
        else -> changing
    }
    Text(
        when {
            changing.isEmpty() -> stringResource(R.string.choose_nobody_changes, photos.size)
            still.isEmpty() -> stringResource(R.string.choose_everyone_changes)
            else -> pluralSomeChange(changing.size, people.size, photos.size)
        },
        Modifier.padding(8.dp, 4.dp, 8.dp, 12.dp), style = MaterialTheme.typography.bodyLarge,
    )
    BoxWithConstraints {
        val gap = 6.dp
        // Beyond four photos the columns scroll, and the last one is cut to show that there are more.
        val column = if (photos.size <= 4) ((maxWidth - gap * (photos.size - 1)) / photos.size).coerceAtMost(120.dp) else 78.dp
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
            for ((index, item) in photos.withIndex()) FaceColumn(index, item, rows.map { it.closeUps[index] }, item.key in pick.kept, index == shown, Modifier.width(column), onToggle, onHold)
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
    index: Int, item: MediaItem, faces: List<Area?>, kept: Boolean, shown: Boolean, modifier: Modifier, onToggle: (Int) -> Unit, onHold: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val frame by animateColorAsState(if (kept) MaterialTheme.colorScheme.primary else if (shown) Color.White else Color.Transparent)
    val pictures = closeUps(item, faces.filterNotNull())
    Column(
        modifier.springy().clip(shape).background(if (kept) Color(0x38FFD48A) else Color.Transparent).border(3.dp, frame, shape)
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
