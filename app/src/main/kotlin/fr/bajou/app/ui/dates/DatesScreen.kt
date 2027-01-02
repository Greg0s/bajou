package fr.bajou.app.ui.dates

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import fr.bajou.app.R
import fr.bajou.app.ui.Celebrate
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.MediaPicture
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.ProgressBar
import fr.bajou.app.ui.QuietButton
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.SelectableTile
import fr.bajou.app.ui.Steps
import fr.bajou.app.ui.formatCount
import fr.bajou.app.ui.glass
import fr.bajou.app.ui.is24Hour
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.springy
import fr.bajou.core.details.Change
import fr.bajou.core.details.SkipReason
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.map.Place
import fr.bajou.core.media.MediaItem
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.withContext

class DatesActions(
    val onBack: () -> Unit = {},
    val onPlace: (Change<GeoPoint>) -> Unit = {},
    val onDate: (LocalDateTime) -> Unit = {},
    val onRemoveDate: () -> Unit = {},
    val onToggle: (MediaItem) -> Unit = {},
    val onApply: () -> Unit = {},
    val onLater: () -> Unit = {},
    val onNever: () -> Unit = {},
    val onUndoNever: () -> Unit = {},
    val onBringBack: () -> Unit = {},
    val onContinue: () -> Unit = {},
    val onRepair: (List<MediaItem>) -> Unit = {},
    /** Null on the screen about files that the person chose. */
    val onOthers: (() -> Unit)? = null,
)

@Composable
fun DatesScreen(state: DatesState, atlas: Atlas?, dots: List<GeoPoint>, actions: DatesActions) {
    val draft = (state as? DatesState.Editing)?.draft
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking && draft != null) return PlacePicker(
        draft, atlas, dots, onBack = { picking = false },
        onPick = { actions.onPlace(it); picking = false },
    )
    val point = draft?.shownPlace
    val map = rememberMapState(point)
    LaunchedEffect(point) { if (point != null) map.glideTo(point, maxOf(map.zoom, 10.0)) }
    MapScreen(atlas, map, dots, actions.onBack, action = {
        if (actions.onOthers != null) TextButton(
            actions.onOthers, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
        ) { Text(stringResource(R.string.dates_others)) }
    }) { haze ->
        if (draft != null && point != null && !draft.hasSeveralPlaces) Pin(draft.items.firstOrNull() ?: draft.all.first())
        Panel(haze) {
            Steps(state, key = { it::class }) { Step(it, atlas, actions) { picking = true } }
        }
    }
}

@Composable
private fun Step(state: DatesState, atlas: Atlas?, actions: DatesActions, onPickPlace: () -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    when (state) {
        is DatesState.Editing -> {
            Dropped(state.dropped, actions.onUndoNever)
            Editing(state.draft, atlas, actions, onPickPlace)
        }
        is DatesState.Reading -> {
            Title(stringResource(R.string.dates_reading))
            if (state.toRead > 0) Text(plural(R.plurals.dates_reading_left, state.toRead), style = MaterialTheme.typography.bodyLarge)
        }
        is DatesState.Working -> {
            Title(stringResource(R.string.dates_working))
            ProgressBar(state.done.toFloat() / state.total, Glass.Day, Modifier.fillMaxWidth())
            Text(stringResource(R.string.dates_working_count, formatCount(state.done), formatCount(state.total)), style = MaterialTheme.typography.bodyMedium)
        }
        is DatesState.Done -> Done(state, actions)
        is DatesState.Repair -> {
            Title(plural(R.plurals.dates_repair_title, state.items.size))
            Text(stringResource(R.string.dates_repair_text), style = MaterialTheme.typography.bodyLarge)
            MainButton(stringResource(R.string.dates_repair)) { actions.onRepair(state.items) }
        }
        is DatesState.NothingLeft -> {
            Dropped(state.dropped, actions.onUndoNever)
            Title(stringResource(if (state.skippedSome || state.placeless > 0) R.string.dates_nothing_left else R.string.dates_all_placed))
            MainButton(stringResource(R.string.done), onClick = actions.onBack)
            if (state.placeless > 0) QuietButton(plural(R.plurals.dates_bring_back, state.placeless), onClick = actions.onBringBack)
        }
    }
}

/** The part of the screen that stays visible above the panel is centered here. */
private const val FOCUS = 0.3f

/** The map behind everything, with the title on top. */
@Composable
internal fun MapScreen(
    atlas: Atlas?, state: MapState, dots: List<GeoPoint>, onBack: () -> Unit, focus: Float = FOCUS, interactive: Boolean = false, covered: Dp = 64.dp,
    action: @Composable () -> Unit = {}, content: @Composable BoxScope.(HazeState) -> Unit,
) = Box(Modifier.fillMaxSize().background(MapColors.Sea)) {
    val haze = rememberHazeState()
    val description = stringResource(R.string.dates_map_description)
    WorldMapView(
        atlas?.map, atlas?.places, state, Modifier.hazeSource(haze).semantics { contentDescription = description }, focus, dots, interactive,
        covered + WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding(),
    )
    // Keeps the title and the clock readable, whatever part of the map is behind them.
    Box(Modifier.fillMaxWidth().heightIn(min = 180.dp).background(Brush.verticalGradient(listOf(Color(0xB3231C47), Color.Transparent))))
    content(haze)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(Modifier.safeDrawingPadding()) { ScreenHeader(stringResource(R.string.dates_title), onBack) { action() } }
    }
}

/** The photo, right above its place. */
@Composable
internal fun BoxScope.Pin(item: MediaItem, focus: Float = FOCUS) = Column(
    // The tip of the pin, not its middle, is on the place.
    Modifier.align(BiasAlignment(0f, 2 * focus - 1)).layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, 0) { placeable.place(0, -placeable.height) }
    },
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val shape = RoundedCornerShape(22.dp)
    Box(contentAlignment = Alignment.BottomCenter, modifier = Modifier.padding(bottom = 8.dp)) {
        Box(Modifier.layout { m, c -> m.measure(c).let { p -> layout(p.width, p.height) { p.place(0, p.height / 2 - 2.dp.roundToPx()) } } }.rotate(45f).size(16.dp).background(Palette.Honey, RoundedCornerShape(3.dp)))
        MediaPicture(item, 320, Modifier.size(76.dp).clip(shape).background(Palette.Rug).border(4.dp, Palette.Honey, shape), crop = true)
    }
}

@Composable
internal fun BoxScope.Panel(haze: HazeState, content: @Composable ColumnScope.() -> Unit) = CompositionLocalProvider(LocalContentColor provides Glass.Day.text) {
    Column(
        // Leaves the title and the pin visible: with large text the panel scrolls.
        Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(12.dp, 96.dp, 12.dp, 12.dp).fillMaxWidth()
            .glass(Glass.Day, RoundedCornerShape(32.dp), haze).verticalScroll(rememberScrollState()).padding(16.dp),
        Arrangement.spacedBy(12.dp), content = content,
    )
}

@Composable
private fun Title(text: String) = Text(text, Modifier.padding(horizontal = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun Editing(draft: Draft, atlas: Atlas?, actions: DatesActions, onPickPlace: () -> Unit) {
    var choosing by rememberSaveable(draft.all.first().id) { mutableStateOf(false) }
    var dating by rememberSaveable { mutableStateOf(false) }
    val gap = draft.gap
    Title(plural(if (gap != null) R.plurals.dates_gap else R.plurals.dates_selected, draft.items.size))
    if (gap != null) {
        val town = placeName(gap.suggestion, atlas)
        Text(
            if (gap.suggestion == null) stringResource(R.string.dates_no_suggestion)
            else pluralStringResource(R.plurals.dates_neighbors, gap.neighbors, formatCount(gap.neighbors), town.orEmpty()),
            Modifier.padding(horizontal = 4.dp), color = Glass.Day.softText, style = MaterialTheme.typography.bodyLarge,
        )
    }
    if (choosing || gap == null && draft.all.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(draft.all, key = { it.id }) { SelectableTile(it, it in draft.items, Modifier.size(84.dp)) { actions.onToggle(it) } }
    }
    PlaceRow(draft, atlas, onPickPlace)
    DateRow(draft) { dating = true }
    if (draft.date == Change.Remove) Text(
        stringResource(R.string.dates_removed_help), Modifier.padding(horizontal = 4.dp), color = Glass.Day.softText, style = MaterialTheme.typography.bodyMedium,
    )
    val needsPlace = gap != null && draft.place == Change.Keep && draft.date == Change.Keep
    if (needsPlace) MainButton(stringResource(R.string.dates_choose_place), onClick = onPickPlace)
    else MainButton(plural(R.plurals.dates_apply, draft.items.size), enabled = draft.isReady, onClick = actions.onApply)
    if (gap != null) FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
        if (draft.all.size > 1 && !choosing) SmallButton(R.string.dates_one_by_one) { choosing = true }
        SmallButton(R.string.dates_later, actions.onLater)
        // Says what it is about as soon as some files are left out.
        val never = if (draft.items.size in 1 until draft.all.size) plural(R.plurals.dates_never_these, draft.items.size) else stringResource(R.string.dates_never)
        SmallButton(never, enabled = draft.items.isNotEmpty(), onClick = actions.onNever)
    }
    if (dating) DateDialogs(
        draft, onDismiss = { dating = false }, onRemove = { actions.onRemoveDate(); dating = false }, onPick = { actions.onDate(it); dating = false },
    )
}

/** Right after files were left without a place, for a tap made by mistake. */
@Composable
private fun Dropped(count: Int, onUndo: () -> Unit) {
    if (count > 0) Row(Modifier.fillMaxWidth().padding(start = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(plural(R.plurals.dates_dropped, count), Modifier.weight(1f), color = Glass.Day.softText, style = MaterialTheme.typography.bodyMedium)
        SmallButton(R.string.undo, onUndo)
    }
}

@Composable
internal fun SmallButton(label: Int, onClick: () -> Unit) = SmallButton(stringResource(label), onClick = onClick)

@Composable
private fun SmallButton(label: String, enabled: Boolean = true, onClick: () -> Unit) = TextButton(
    onClick, Modifier.heightIn(min = 48.dp).springy(enabled), enabled, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
) { Text(label, textAlign = TextAlign.Center) }

@Composable
private fun PlaceRow(draft: Draft, atlas: Atlas?, onEdit: () -> Unit) = DetailRow(
    R.drawable.ic_place,
    stringResource(
        when {
            draft.isSuggestion -> R.string.dates_place_suggested
            draft.place != Change.Keep -> R.string.dates_place_new
            else -> R.string.dates_place_current
        },
    ),
    when {
        draft.place == Change.Remove -> stringResource(R.string.dates_place_removed)
        draft.hasSeveralPlaces -> stringResource(R.string.dates_place_several)
        draft.shownPlace == null -> stringResource(R.string.dates_place_none)
        else -> placeName(draft.shownPlace, atlas).orEmpty()
    },
    stringResource(R.string.dates_edit_place), onEdit,
)

@Composable
private fun DateRow(draft: Draft, onEdit: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val current = draft.items.ifEmpty { draft.all }
    val length = Duration.between(current.first().takenAt, current.last().takenAt)
    val (label, value) = when (val date = draft.date) {
        Change.Remove -> R.string.dates_date_new to stringResource(R.string.dates_date_removed)
        is Change.To -> R.string.dates_date_new to formatDays(date.value.toLocalDateTime(), (date.value + length).toLocalDateTime(), is24Hour())
        Change.Keep -> R.string.dates_date_current to
            if (current.all { it.key in draft.undated }) stringResource(R.string.dates_date_none)
            else formatDays(current.first().takenAt.atZone(zone).toLocalDateTime(), current.last().takenAt.atZone(zone).toLocalDateTime(), is24Hour())
    }
    DetailRow(R.drawable.ic_calendar, stringResource(label), value, stringResource(R.string.dates_edit_date), onEdit)
}

@Composable
private fun DetailRow(@DrawableRes icon: Int, label: String, value: String, action: String, onEdit: () -> Unit) =
    Surface(onEdit, Modifier.fillMaxWidth().springy(), color = Glass.Day.tile, contentColor = Glass.Day.text, shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.heightIn(min = 64.dp).padding(16.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(label, color = Glass.Day.softText, style = MaterialTheme.typography.bodyMedium)
                Text(value, style = MaterialTheme.typography.titleMedium)
            }
            Text(stringResource(R.string.dates_edit), Modifier.semantics { contentDescription = action }.underlined(), style = MaterialTheme.typography.labelLarge)
        }
    }

private fun Modifier.underlined() = drawBehind { drawLine(Palette.Ink, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }

@Composable
private fun Done(state: DatesState.Done, actions: DatesActions) {
    Celebrate(state.changed > 0 && !state.hasMore)
    Title(if (state.changed > 0) plural(R.plurals.dates_changed, state.changed) else stringResource(R.string.dates_changed_none))
    for ((reason, count) in state.skipped.toSortedMap()) Text(
        plural(
            when (reason) {
                SkipReason.Unsupported -> R.plurals.dates_skipped_unsupported
                SkipReason.Unreachable -> R.plurals.dates_skipped_unreachable
                SkipReason.CheckFailed -> R.plurals.dates_skipped_check
                SkipReason.WriteFailed -> R.plurals.dates_skipped_write
                SkipReason.Busy -> R.plurals.dates_skipped_busy
            },
            count,
        ),
        Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyLarge,
    )
    if (state.hasMore) MainButton(stringResource(R.string.dates_continue), onClick = actions.onContinue)
    else MainButton(stringResource(R.string.done), onClick = actions.onBack)
}

/** The name of the town at [point], or its coordinates far from everything. Null while it is searched. */
@Composable
internal fun placeName(point: GeoPoint?, atlas: Atlas?): String? {
    val work = LocalMapWork.current
    val found by produceState<Pair<GeoPoint, Place?>?>(null, point, atlas) {
        value = if (point == null || atlas == null) null else withContext(work) { point to atlas.places.nearest(point) }
    }
    val (at, place) = found?.takeIf { it.first == point } ?: return null
    return when {
        place == null -> formatCoordinates(at)
        place.point.distanceKm(at) > 12 -> stringResource(R.string.dates_near, formatTown(place))
        else -> formatTown(place)
    }
}
