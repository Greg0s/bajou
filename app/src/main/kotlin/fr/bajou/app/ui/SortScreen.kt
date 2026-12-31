package fr.bajou.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Verdict

/** What a feature offers to do with the files just kept. */
class NextStep(@StringRes val label: Int, @DrawableRes val icon: Int, val open: (keptIds: List<Long>) -> Unit)

@Composable
fun nextSteps(features: List<Feature>, navigator: Navigator) = features.mapNotNull { it.afterSorting }.mapNotNull { after ->
    val visible by after.visible.collectAsStateWithLifecycle(false)
    if (visible) NextStep(after.label, after.icon) { navigator.replace(after.route(it)) } else null
}

@Composable
fun SortScreen(
    lot: LotId, state: SortState, actions: SortActions, onBack: () -> Unit, onReview: () -> Unit,
    whileSorting: List<SortingExtra> = emptyList(), next: List<NextStep> = emptyList(),
) = EveningTheme {
    Scenes(state, key = { if (it is SortState.Finished) 2 else if (it is SortState.Grid) 1 else 0 }) { Step(lot, it, actions, onBack, onReview, whileSorting, next) }
}

@Composable
private fun Step(
    lot: LotId, state: SortState, actions: SortActions, onBack: () -> Unit, onReview: () -> Unit,
    whileSorting: List<SortingExtra>, next: List<NextStep>,
) {
    if (state is SortState.Finished) {
        var changed by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) { changed = true }
        RoomBackground(if (changed) state.after else state.before, state.wall) { haze ->
            // A month is a step, the room lighting up is the big moment.
            Celebrate(state.kept + state.discarded > 0, big = state.after.lit && !state.before.lit)
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                ScreenHeader(lotName(lot), onBack) {
                    if (state.canUndo) HeaderButton(R.drawable.ic_undo, if (state.fromGrid) R.string.grid_back else R.string.sort_undo_last, actions::undo)
                }
                Finished(lot, state, haze, onBack, onReview, next)
            }
        }
    } else if (state is SortState.Grid) GridScreen(lotName(lot), state, sizes = lot == LotId.HeavyVideos, actions, onBack)
    else BlurredRoom {
        val sorting = state as? SortState.Sorting
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            ScreenHeader(lotName(lot), onBack) { if (sorting != null) HeaderButton(R.drawable.ic_grid, R.string.grid_all) { actions.show(SortMode.Grid) } }
            if (sorting != null) Sorting(sorting, actions::decide, actions::undo, whileSorting) else Loading()
        }
    }
}

/** The way from the grid to one by one and back is always at the same place. */
@Composable
internal fun HeaderButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) =
    TextButton(onClick, Modifier.heightIn(min = 48.dp).springy(), colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
        Icon(painterResource(icon), null, Modifier.padding(end = 8.dp).size(20.dp))
        Text(stringResource(label))
    }

@Composable
private fun Sorting(state: SortState.Sorting, onDecide: (MediaItem, Verdict) -> Unit, onUndo: () -> Unit, extras: List<SortingExtra>) = Column {
    val item = state.item
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(1) }
    // Which side each photo left on: it comes back from there when the decision is undone.
    val gone = remember { HashMap<MediaKey, Verdict>() }
    val card = remember(item.key) {
        SwipeState(scope, { width }, back = gone.remove(item.key)) {
            gone[item.key] = it
            haptics.performHapticFeedback(if (it == Verdict.Keep) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
            onDecide(item, it)
        }
    }
    Progress(state)
    Pile(state, card, Modifier.weight(1f).fillMaxWidth().padding(24.dp, 20.dp).onSizeChanged { width = it.width.coerceAtLeast(1) })
    for (extra in extras) extra(item) { card.leave(Verdict.Keep) }
    Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 12.dp), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        RoundButton(R.drawable.ic_close, R.string.discard, 72.dp, Palette.Rug, Palette.Ink) { card.leave(Verdict.Discard) }
        RoundButton(R.drawable.ic_undo, R.string.undo, 52.dp, Glass.Evening.pane, Color.White, enabled = state.canUndo, onClick = onUndo)
        RoundButton(R.drawable.ic_check, R.string.keep, 72.dp, Palette.Honey, Palette.Ink) { card.leave(Verdict.Keep) }
    }
}

/** The word stays under the icon: nobody should have to guess what a cross does to a photo. */
@Composable
private fun RoundButton(
    @DrawableRes icon: Int, @StringRes label: Int, size: Dp, color: Color, tint: Color, enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        Modifier.widthIn(min = 84.dp).springy(enabled, 0.94f).clip(RoundedCornerShape(20.dp)).clickable(enabled, role = Role.Button, onClick = onClick)
            .padding(4.dp).alpha(if (enabled) 1f else 0.45f),
        Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size).background(color, CircleShape), Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(28.dp), tint = tint) }
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
    }
}

/** Keeping and discarding empty the hamster's cheeks just the same: the app never pushes to discard. */
@Composable
private fun Progress(state: SortState.Sorting) {
    val done = 1 - state.left.toFloat() / state.total
    val shown by animateFloatAsState(done, tween(250), label = "progress")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(Color(0xE6FFFAF6), RoundedCornerShape(24.dp)).padding(12.dp, 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        val bajou = when {
            done < 0.4f -> R.drawable.hamster_full
            done < 0.8f -> R.drawable.hamster_half
            else -> R.drawable.hamster_slim
        }
        Crossfade(bajou, animationSpec = tween(250), label = "cheeks") { Image(painterResource(it), null, Modifier.size(56.dp)) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
            RollingText(plural(R.plurals.sort_left, state.left), MaterialTheme.typography.titleMedium, color = Palette.Ink)
            ProgressBar(shown, Glass.Day, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Finished(
    lot: LotId, state: SortState.Finished, haze: HazeState, onBack: () -> Unit, onReview: () -> Unit, next: List<NextStep>,
) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), reverseScrolling = true).padding(12.dp), Arrangement.Bottom) {
    Column(Modifier.fillMaxWidth().roomPanel(Glass.Evening, haze).padding(20.dp)) {
        Text(
            if (lot is LotId.Month) stringResource(R.string.sort_month_finished, lotName(lot)) else stringResource(R.string.sort_finished),
            Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge,
        )
        Spacer(Modifier.height(8.dp))
        if (state.kept > 0) Text(plural(R.plurals.sort_kept, state.kept), style = MaterialTheme.typography.bodyLarge)
        if (state.discarded > 0) Text(plural(R.plurals.sort_discarded, state.discarded), style = MaterialTheme.typography.bodyLarge)
        val news = when {
            state.after.lit && !state.before.lit -> R.string.sort_light
            state.after.books > state.before.books -> R.string.sort_book
            else -> null
        }
        if (news != null) Text(stringResource(news), color = Glass.Evening.progress, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(20.dp))
        // One filled button, then what else can be done as tiles, and the way out last, on its own.
        if (state.discarded > 0) MainButton(stringResource(R.string.sort_review), onClick = onReview)
        if (state.kept > 0 && next.isNotEmpty()) StepTiles(next, Modifier.padding(top = if (state.discarded > 0) 12.dp else 0.dp)) { it.open(state.keptIds) }
        if (state.discarded > 0) QuietButton(stringResource(R.string.done), Modifier.padding(top = 8.dp), onClick = onBack)
        else MainButton(stringResource(R.string.done), Modifier.padding(top = 12.dp), onClick = onBack)
    }
}

/** What can be done with the files just kept: two tiles in a row, one under the other when the text is large. */
@Composable
private fun StepTiles(steps: List<NextStep>, modifier: Modifier, onOpen: (NextStep) -> Unit) = Column(modifier, Arrangement.spacedBy(8.dp)) {
    for (row in steps.chunked(if (LocalDensity.current.fontScale > 1.3f) 1 else 2)) Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        for (step in row) PressableTile({ onOpen(step) }, Glass.Evening, Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.padding(14.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(step.icon), null, Modifier.size(22.dp), tint = Glass.Evening.progress)
                Text(stringResource(step.label), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
