package fr.bajou.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.PhoneStorage
import fr.bajou.core.media.StorageSpace
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.Overview
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Wall
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** [emptyFrame] when one more photo can hang on the wall, [pick] while the person chooses what a frame holds. */
data class HomeState(val overview: Overview, val wall: List<MediaItem>, val space: StorageSpace?, val emptyFrame: Boolean = false, val pick: FramePick? = null)

class HomeViewModel(triage: Triage, wall: Wall, storage: PhoneStorage) : ViewModel() {
    val frames = FramePicker(wall, viewModelScope)

    /** Null until the library has been read. The free space is read again whenever the files change. */
    val state = combine(triage.overview, wall.photos, wall.hasRoom, frames.pick) { overview, photos, hasRoom, pick -> HomeState(overview, photos, storage.read(), hasRoom, pick) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** The room shows how the phone is doing, the panel what can be done about it. */
@Composable
fun HomeScreen(
    state: HomeState?, partialAccess: Boolean, features: List<FeatureTile>,
    onSort: (LotId) -> Unit, onLots: () -> Unit, onReview: () -> Unit, onChangeAccess: () -> Unit, frames: FrameActions, onSettings: () -> Unit,
) {
    // The room comes into focus once the photos are known.
    Scenes(state, key = { it == null }) {
        if (it == null) BlurredRoom { Loading() } else Home(it, partialAccess, features, onSort, onLots, onReview, onChangeAccess, frames, onSettings)
    }
}

@Composable
private fun Home(
    state: HomeState, partialAccess: Boolean, features: List<FeatureTile>,
    onSort: (LotId) -> Unit, onLots: () -> Unit, onReview: () -> Unit, onChangeAccess: () -> Unit, frames: FrameActions, onSettings: () -> Unit,
) {
    val overview = state.overview
    val room = overview.room
    val glass = if (room.lit) Glass.Evening else Glass.Day
    val opening = rememberOpening()
    val touch = rememberFrameTouch(state, frames)
    RoomBackground(room, state.wall, opening, touch.change) { haze ->
        // Behind the sheet, nothing is read aloud.
        BoxWithConstraints(Modifier.fillMaxSize().then(if (state.pick != null) Modifier.clearAndSetSemantics {} else Modifier)) {
            val title = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
            val free = with(LocalDensity.current) { roomBottom(maxWidth.toPx(), maxHeight.toPx(), (title + 60.dp).toPx(), if (room.lit) eveningRoom else dayRoom).toDp() }
            RoomPage(
                {
                    Row(Modifier.heightIn(min = free - title - PANEL_MARGIN).padding(24.dp, 16.dp, 16.dp, 0.dp).rises(opening)) {
                        Text(
                            stringResource(if (!room.lit) R.string.home_messy else if (!room.tidy) R.string.home_fresh else R.string.home_tidy),
                            Modifier.weight(1f).padding(top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge,
                        )
                        IconButton(onSettings, Modifier.springy(to = 0.92f)) { Icon(painterResource(R.drawable.ic_sliders), stringResource(R.string.settings)) }
                    }
                },
                {
                    CompositionLocalProvider(LocalContentColor provides glass.text) {
                        Column(
                            Modifier.padding(PANEL_MARGIN).rises(opening, 1).fillMaxWidth().roomPanel(glass, haze).padding(12.dp).animateContentSize(Motion.out(300)),
                            Arrangement.spacedBy(12.dp),
                        ) {
                            Summary(overview, state.space, glass)
                            // Above the tiles, so that the next thing to do never needs scrolling, however many features there are.
                            Actions(overview, onSort, onReview)
                            if (partialAccess) PartialAccess(onChangeAccess)
                            Tiles(listOf(sortTile(overview, onLots)) + features, glass, opening)
                        }
                    }
                },
            )
            FrameButtons(if (room.lit) eveningRoom else dayRoom, state, touch, frames)
        }
        FrameSheet(state, haze, frames)
    }
}

private val PANEL_MARGIN = 12.dp

@Composable
private fun sortTile(overview: Overview, onLots: () -> Unit) = FeatureTile(
    R.string.lots_title, R.drawable.ic_cards, overview.pendingCount.toLong(),
    if (overview.pendingCount > 0) plural(R.plurals.home_pending, overview.pendingCount) else stringResource(R.string.home_all_sorted), onLots,
)

/** What a tile shows. [left] is null while the feature is still counting. */
data class FeatureTile(@StringRes val label: Int, @DrawableRes val icon: Int, val left: Long?, val detail: String?, val open: () -> Unit)

@Composable
fun featureTiles(features: List<Feature>, navigator: Navigator) = features.map { feature ->
    val left by feature.left.collectAsStateWithLifecycle(feature.lastLeft)
    FeatureTile(feature.label, feature.icon, left, left?.let { feature.describe(it) }) { navigator.open(feature.route) }
}

/** Takes [by] less room above and below than it covers: the space around a text button already looks empty. */
private fun Modifier.tucked(by: Dp) = layout { measurable, constraints ->
    val placed = measurable.measure(constraints)
    val less = by.roundToPx()
    layout(placed.width, placed.height - 2 * less) { placed.place(0, -less) }
}

/** Small tiles, three in a row, so that the room keeps its place. Large text needs wider ones. */
@Composable
private fun Tiles(tiles: List<FeatureTile>, glass: Glass, opening: () -> Float) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val columns = if (LocalDensity.current.fontScale > 1.15f) 2 else 3
    tiles.chunked(columns).forEachIndexed { i, row ->
        Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
            row.forEachIndexed { j, tile -> Tile(tile, glass, Modifier.weight(1f).fillMaxHeight().rises(opening, 2 + i + j)) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Tile(tile: FeatureTile, glass: Glass, modifier: Modifier) = PressableTile(tile.open, glass, modifier) {
    Column(Modifier.padding(12.dp, 8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Icon(painterResource(tile.icon), null, Modifier.size(22.dp))
            // The line below says the same in words.
            if (tile.left == 0L) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = glass.progress)
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(tile.label), style = MaterialTheme.typography.titleSmall)
        Text(tile.detail ?: stringResource(R.string.tile_counting), color = glass.softText, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Summary(overview: Overview, space: StorageSpace?, glass: Glass) = Column(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            when {
                overview.itemCount == 0 -> stringResource(R.string.home_empty)
                overview.room.tidy -> stringResource(R.string.home_nothing_to_do)
                overview.room.lit -> plural(R.plurals.home_arrived, overview.pendingCount)
                else -> plural(R.plurals.home_items, overview.itemCount)
            },
            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
        )
        if (space != null) Text(stringResource(R.string.home_share_free, formatSize(space.total - space.used)), style = MaterialTheme.typography.labelMedium)
    }
    if (space != null) StorageBar(space, overview.sizeBytes, glass)
}

/** What the app can act on, in color, next to everything else that fills the phone. The rest of the bar is free. */
@Composable
fun StorageBar(space: StorageSpace, media: Long, glass: Glass, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(6.dp)) {
    val other = glass.text.copy(alpha = 0.42f)
    val used by animateFloatAsState(space.used.toFloat() / space.total, Motion.out(900), label = "used")
    val mine by animateFloatAsState(media.coerceAtMost(space.used).toFloat() / space.total, Motion.out(900), label = "media")
    Canvas(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).clearAndSetSemantics {}) {
        val gap = 2.dp.toPx()
        drawRect(glass.text.copy(alpha = 0.14f))
        drawRect(other, size = Size(size.width * used, size.height))
        // At least a dot: a small share must not look like nothing.
        val width = (size.width * mine).coerceAtLeast(if (media > 0) size.height else 0f)
        drawRect(glass.progress, size = Size(width, size.height))
        if (media > 0 && media < space.used) drawRect(Color.White, Offset(width, 0f), Size(gap, size.height))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Share(glass.progress, stringResource(R.string.home_share_media, formatSize(media)))
        Share(other, stringResource(R.string.home_share_other, formatSize((space.used - media).coerceAtLeast(0))))
    }
}

@Composable
private fun Share(color: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Box(Modifier.size(8.dp).background(color, CircleShape))
    Text(text, style = MaterialTheme.typography.labelMedium)
}

@Composable
fun ProgressBar(progress: Float, glass: Glass, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(progress, Motion.out(500), label = "progress")
    LinearProgressIndicator(
        { shown }, modifier.height(10.dp), color = glass.progress, trackColor = glass.text.copy(alpha = 0.18f), strokeCap = StrokeCap.Round,
        gapSize = (-10).dp, drawStopIndicator = {},
    )
}

@Composable
private fun PartialAccess(onChange: () -> Unit) = Column(Modifier.padding(horizontal = 8.dp)) {
    Text(stringResource(R.string.home_partial), style = MaterialTheme.typography.bodyMedium)
    TextButton(
        onChange, Modifier.heightIn(min = 48.dp).springy(), contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
    ) { Text(stringResource(R.string.home_partial_action)) }
}

@Composable
private fun Actions(overview: Overview, onSort: (LotId) -> Unit, onReview: () -> Unit) {
    val next = overview.nextLot
    if (next != null) MainButton(
        when (val id = next.id) {
            LotId.HeavyVideos -> stringResource(R.string.sort_heavy_videos)
            LotId.Screenshots -> stringResource(R.string.sort_screenshots)
            is LotId.Month -> stringResource(R.string.sort_month, formatOfMonth(id.month))
            is LotId.Folder -> lotName(id)
        },
    ) { onSort(next.id) }
    if (overview.toDiscard.isEmpty()) return
    val review = plural(R.plurals.home_review, overview.toDiscard.size)
    // One filled button per screen: checking becomes the main action once everything is sorted.
    if (next == null) MainButton(review, onClick = onReview)
    else TextButton(
        onReview, Modifier.fillMaxWidth().tucked(8.dp).heightIn(min = 48.dp).springy(), colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
    ) { Text(review) }
}
