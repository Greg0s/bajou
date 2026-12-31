package fr.bajou.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.core.triage.SortMode
import kotlinx.coroutines.launch

/** How many files are still to come, below the last one seen whole. */
private fun LazyGridState.below(total: Int): Int = with(layoutInfo) {
    val end = viewportEndOffset - afterContentPadding
    total - 1 - (visibleItemsInfo.lastOrNull { it.offset.y + it.size.height <= end }?.index ?: -1)
}

/**
 * A whole lot at a glance. What is touched is discarded, and the rest is kept in one go, but only once the person has gone down to the end:
 * nothing is decided about a photo that never showed. [sizes] replaces the length of videos.
 */
@Composable
internal fun GridScreen(title: String, state: SortState.Grid, sizes: Boolean, actions: SortActions, onBack: () -> Unit) {
    val files = state.files
    val grid = rememberLazyGridState(state.startAt)
    val scope = rememberCoroutineScope()
    val below by remember(files.size) { derivedStateOf { grid.below(files.size) } }
    var seen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(below) { if (below == 0) seen = true }
    var large by rememberSaveable { mutableIntStateOf(-1) }
    BlurredRoom {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            ScreenHeader(title, onBack) { HeaderButton(R.drawable.ic_cards, R.string.grid_one_by_one) { actions.show(SortMode.OneByOne) } }
            LazyVerticalGrid(
                GridCells.Adaptive(104.dp), Modifier.weight(1f), grid, contentPadding = PaddingValues(8.dp, 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(files, key = { _, item -> item.id }) { i, item ->
                    val marked = item.key in state.marked
                    GridTile(item, marked, sizes, onOpen = { large = i }) { actions.mark(item, !marked) }
                }
            }
            Text(
                if (state.marked.isEmpty()) stringResource(R.string.grid_hint) else plural(R.plurals.grid_marked, state.marked.size),
                Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 0.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
            )
            val buttons = Modifier.padding(12.dp)
            if (seen) MainButton(
                when (state.marked.size) {
                    0 -> stringResource(R.string.grid_keep_all)
                    files.size -> stringResource(R.string.grid_discard_all)
                    else -> stringResource(R.string.grid_done, formatCount(files.size - state.marked.size), formatCount(state.marked.size))
                },
                buttons, onClick = actions::keepRest,
            ) else Button(
                { scope.launch { grid.animateScrollBy(with(grid.layoutInfo) { viewportSize.height - (visibleItemsInfo.firstOrNull()?.size?.height ?: 0) / 2f }, Motion.out(520)) } },
                buttons.fillMaxWidth().heightIn(min = 58.dp).springy(), colors = ButtonDefaults.buttonColors(containerColor = Glass.Evening.pane, contentColor = Color.White),
            ) { Text(stringResource(R.string.grid_more, formatCount(below)), textAlign = TextAlign.Center) }
        }
        // Kept while it closes: there would be nothing left to fade.
        var last by remember { mutableIntStateOf(0) }
        if (large >= 0) last = large
        BackHandler(large >= 0) { large = -1 }
        AnimatedVisibility(large >= 0, enter = fadeIn(Motion.out(180)) + scaleIn(Motion.out(260), 0.94f), exit = fadeOut(Motion.out(160)) + scaleOut(Motion.out(180), 0.96f)) {
            LargeView(
                files, last.coerceAtMost(files.lastIndex), { it.key in state.marked }, onMark = actions::mark,
                onPage = { page -> last = page; scope.launch { if (grid.layoutInfo.visibleItemsInfo.none { it.index == page }) grid.scrollToItem(page) } },
            ) { large = -1 }
        }
    }
}

@Composable
private fun GridTile(item: MediaItem, marked: Boolean, sizes: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    val mark by animateFloatAsState(if (marked) 1f else 0f, Motion.out(200), label = "mark")
    val verdict = stringResource(if (marked) R.string.discard else R.string.keep)
    Box(
        Modifier.aspectRatio(1f).springy().clip(RoundedCornerShape(12.dp))
            .combinedClickable(role = Role.Checkbox, onLongClickLabel = stringResource(R.string.grid_enlarge), onLongClick = onOpen, onClick = onToggle)
            .semantics { stateDescription = verdict },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { val scale = 1 - 0.12f * mark; scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(12.dp))) {
            MediaPicture(item, 320, Modifier.fillMaxSize().graphicsLayer { alpha = 1 - 0.62f * mark }, crop = true, placeholder = Glass.Evening.tile)
            if (item.kind == MediaKind.Video) Row(
                Modifier.align(Alignment.BottomStart).padding(6.dp).background(OverPhoto, CircleShape).padding(6.dp, 3.dp, 9.dp, 3.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_play), null, Modifier.size(13.dp), tint = Color.White)
                Text(if (sizes) formatSize(item.sizeBytes) else formatLength(item.duration), color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
        Icon(
            painterResource(R.drawable.ic_close), null,
            Modifier.align(Alignment.Center).graphicsLayer { alpha = mark; val scale = 0.7f + 0.3f * mark; scaleX = scale; scaleY = scale }
                .size(40.dp).background(Palette.Rug, CircleShape).padding(9.dp),
            tint = Palette.Ink,
        )
    }
}

/** One file as large as the screen, over the grid. A finger slides to its neighbours. */
@Composable
internal fun LargeView(
    files: List<MediaItem>, start: Int, marked: (MediaItem) -> Boolean, onMark: (MediaItem, Boolean) -> Unit, onPage: (Int) -> Unit = {}, onClose: () -> Unit,
) = Box(Modifier.fillMaxSize().background(Color(0xFF120E26))) {
    val pages = rememberPagerState(start) { files.size }
    LaunchedEffect(pages.settledPage) { onPage(pages.settledPage) }
    HorizontalPager(pages, Modifier.fillMaxSize(), pageSpacing = 16.dp, key = { files[it].id }) { page ->
        val item = files[page]
        val picture = rememberPicture(item, 1600) ?: rememberPicture(item, 320)
        val description = describe(item)
        Box(Modifier.fillMaxSize().semantics { contentDescription = description }) {
            if (item.kind == MediaKind.Video) VideoPicture(item, picture, Modifier.fillMaxSize(), PaddingValues(16.dp, 16.dp, 16.dp, 90.dp), Modifier.safeDrawingPadding()) {}
            else ZoomablePicture(item, picture, rememberZoom(), Modifier.fillMaxSize())
        }
    }
    val item = files.getOrNull(pages.currentPage) ?: return@Box
    Row(Modifier.safeDrawingPadding().fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        FilledIconButton(onClose, Modifier.size(48.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = OverPhoto, contentColor = Color.White)) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.grid_back))
        }
        Text(
            stringResource(R.string.lot_detail, formatDate(item.takenAt), formatSize(item.sizeBytes)),
            Modifier.background(OverPhoto, CircleShape).padding(14.dp, 8.dp), color = Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
    val discard = marked(item)
    Button(
        { onMark(item, !discard) }, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp).heightIn(min = 58.dp).widthIn(min = 180.dp).springy(),
        colors = ButtonDefaults.buttonColors(containerColor = if (discard) Palette.Honey else Palette.Rug, contentColor = Palette.Ink),
    ) {
        Icon(painterResource(if (discard) R.drawable.ic_undo else R.drawable.ic_close), null, Modifier.padding(end = 8.dp).size(22.dp))
        Text(stringResource(if (discard) R.string.grid_keep_after_all else R.string.discard))
    }
}
