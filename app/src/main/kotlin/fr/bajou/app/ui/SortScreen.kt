package fr.bajou.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.chrisbanes.haze.HazeState
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.RoomState
import fr.bajou.core.triage.SortSession
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.Wall
import fr.bajou.data.uri
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface SortState {
    data object Loading : SortState
    data class Sorting(val item: MediaItem, val position: Int, val total: Int, val canUndo: Boolean, /** The next ones, read ahead: the first already lies under the photo being decided. */ val upcoming: List<MediaItem> = emptyList()) : SortState
    data class Finished(
        val keptIds: List<Long>, val discarded: Int, val canUndo: Boolean,
        /** The room when the sitting started, then now: the screen shows it changing from one to the other. */
        val before: RoomState, val after: RoomState, val wall: List<MediaItem> = emptyList(),
    ) : SortState {
        val kept get() = keptIds.size
    }
}

/** What a feature offers to do with the files just kept. */
class NextStep(@StringRes val label: Int, @DrawableRes val icon: Int, val open: (keptIds: List<Long>) -> Unit)

@Composable
fun nextSteps(features: List<Feature>, navigator: Navigator) = features.mapNotNull { it.afterSorting }.mapNotNull { after ->
    val visible by after.visible.collectAsStateWithLifecycle(false)
    if (visible) NextStep(after.label, after.icon) { navigator.replace(after.route(it)) } else null
}

class SortViewModel(private val triage: Triage, wall: Wall, lot: LotId) : ViewModel() {
    private lateinit var before: RoomState
    private val session = MutableStateFlow<SortSession?>(null)

    val state = combine(triage.overview, session, wall.photos) { overview, session, photos ->
        if (session == null) return@combine SortState.Loading
        val item = session.current(overview)
        val canUndo = session.history.isNotEmpty()
        if (item == null) SortState.Finished(session.history.filter { overview.verdicts[it] == Verdict.Keep }.map { it.id }, session.count(overview, Verdict.Discard), canUndo, before, overview.room, photos)
        else session.queue.indexOf(item).let { SortState.Sorting(item, it + 1, session.queue.size, canUndo, session.queue.drop(it + 1).take(2)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SortState.Loading)

    init {
        viewModelScope.launch {
            val overview = triage.overview.first()
            before = overview.room
            session.value = SortSession(overview.lot(lot)?.items.orEmpty())
        }
    }

    fun decide(item: MediaItem, verdict: Verdict) {
        session.value = session.value?.decided(item.key) ?: return
        save { triage.decide(item, verdict) }
    }

    fun undo() {
        val last = session.value?.history?.lastOrNull() ?: return
        session.value = session.value?.undone()
        save { triage.undo(last) }
    }

    /** A decision already shown to the person is saved even if they leave the screen at once. */
    private fun save(action: suspend () -> Unit) { viewModelScope.launch { withContext(NonCancellable) { action() } } }
}

@Composable
fun SortScreen(
    lot: LotId, state: SortState, onDecide: (MediaItem, Verdict) -> Unit, onUndo: () -> Unit, onBack: () -> Unit, onReview: () -> Unit,
    onWall: (keptIds: List<Long>) -> Unit, whileSorting: List<SortingExtra> = emptyList(), next: List<NextStep> = emptyList(),
) = EveningTheme {
    Scenes(state, key = { it is SortState.Finished }) { Step(lot, it, onDecide, onUndo, onBack, onReview, onWall, whileSorting, next) }
}

@Composable
private fun Step(
    lot: LotId, state: SortState, onDecide: (MediaItem, Verdict) -> Unit, onUndo: () -> Unit, onBack: () -> Unit, onReview: () -> Unit,
    onWall: (keptIds: List<Long>) -> Unit, whileSorting: List<SortingExtra>, next: List<NextStep>,
) {
    if (state is SortState.Finished) {
        var changed by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) { changed = true }
        RoomBackground(if (changed) state.after else state.before, state.wall) { haze ->
            // A month is a step, the room lighting up is the big moment.
            Celebrate(state.kept + state.discarded > 0, big = state.after.lit && !state.before.lit)
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                ScreenHeader(lotName(lot), onBack) {
                    if (state.canUndo) TextButton(onUndo, Modifier.heightIn(min = 48.dp).springy(), colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                        Icon(painterResource(R.drawable.ic_undo), null, Modifier.padding(end = 8.dp).size(20.dp))
                        Text(stringResource(R.string.sort_undo_last))
                    }
                }
                Finished(lot, state, haze, onBack, onReview, onWall, next)
            }
        }
    } else BlurredRoom {
        val sorting = state as? SortState.Sorting
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Header(lot, onBack, sorting?.let { stringResource(R.string.sort_position, it.position, it.total) })
            if (sorting != null) Sorting(sorting, onDecide, onUndo, whileSorting) else Loading()
        }
    }
}

@Composable
private fun Header(lot: LotId, onBack: () -> Unit, position: String? = null) = ScreenHeader(lotName(lot), onBack) {
    if (position != null) Text(position, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleMedium)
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
    val done = (state.position - 1f) / state.total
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
            RollingText(plural(R.plurals.sort_left, state.total - state.position + 1), MaterialTheme.typography.titleMedium, color = Palette.Ink)
            ProgressBar(shown, Glass.Day, Modifier.fillMaxWidth())
        }
    }
}

private const val CARD_SIDE = 1600

/** Where the photo on top of the pile is. The buttons throw it the same way as the finger. */
@Stable
private class SwipeState(private val scope: CoroutineScope, private val widthOf: () -> Int, back: Verdict?, private val onDecide: (Verdict) -> Unit) {
    val width get() = widthOf()
    var offset by mutableFloatStateOf(if (back == null) 0f else away(back))
        private set

    /** Whether the photo comes back after an undo. */
    val returns = back != null

    /** From 0 to 1 as the photo uncovers the next one. */
    val uncovers get() = (abs(offset) / (width * 0.7f)).coerceIn(0f, 1f)

    /** What the photo is on its way to. Nothing while it comes back by itself: undoing is not a new decision. */
    val leaning get() = if (comingBack || abs(offset) < width * 0.08f) null else if (offset > 0) Verdict.Keep else Verdict.Discard
    private var comingBack by mutableStateOf(returns)
    private var settling: Job? = null
    private var leaving = false
    private var decided = false

    fun comeBack() { if (returns) settling = scope.launch { animate(offset, 0f, animationSpec = Motion.out(320)) { value, _ -> offset = value }; comingBack = false } }

    private fun away(verdict: Verdict) = (if (verdict == Verdict.Keep) 1 else -1) * widthOf() * 1.25f

    fun grab() {
        if (leaving) return
        settling?.cancel()
        comingBack = false
    }

    fun drag(by: Float) { if (!leaving) offset += by }

    fun release(velocity: Float) {
        if (leaving) return
        val side = sign(offset)
        val far = abs(offset) > width * 0.35f
        val flick = abs(velocity) > width * 2 && sign(velocity) == side
        if (far || flick) leave(if (side > 0) Verdict.Keep else Verdict.Discard)
        else settling = scope.launch { animate(offset, 0f, velocity, spring(0.75f, Spring.StiffnessMediumLow)) { value, _ -> offset = value } }
    }

    /** A second touch while the photo flies away changes nothing. */
    fun leave(verdict: Verdict) {
        if (leaving) return
        grab()
        leaving = true
        scope.launch {
            animate(offset, away(verdict), animationSpec = tween(260, easing = LinearOutSlowInEasing)) { value, _ -> offset = value }
            decide(verdict)
        }.invokeOnCompletion { decide(verdict) }
    }

    /** Leaving the screen in the middle of the flight must not lose the decision. */
    private fun decide(verdict: Verdict) {
        if (decided) return
        decided = true
        onDecide(verdict)
    }
}

/**
 * Swipe right to keep, left to discard. The buttons below do the same without any gesture.
 * The next photo lies under the first one for real: it shows as soon as the first one moves, and it is the very same card that is decided next.
 */
@Composable
private fun Pile(state: SortState.Sorting, card: SwipeState, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    // A light tick tells the finger that letting go now decides.
    LaunchedEffect(card) {
        card.comeBack()
        snapshotFlow { abs(card.offset) > card.width * 0.35f }.drop(1).collect { if (it) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    }
    Box(
        modifier.draggable(
            rememberDraggableState(card::drag), Orientation.Horizontal, onDragStarted = { card.grab() }, onDragStopped = { card.release(it) },
        ),
    ) {
        val pile = listOf(state.item) + state.upcoming
        // Under every photo: the prints below take the shape of the next one while the first one leaves.
        for (depth in pile.indices.take(2)) if (state.position + depth < state.total) key(pile[depth].key) {
            Prints(pile[depth], Modifier.align(Alignment.Center)) { if (depth == 0) 1 - card.uncovers else card.uncovers }
        }
        for (depth in pile.indices.reversed()) key(pile[depth].key) {
            PhotoCard(pile[depth], depth, card, Modifier.align(Alignment.Center))
        }
        SwipeLabel(R.string.keep, card, Verdict.Keep, Modifier.align(Alignment.TopStart))
        SwipeLabel(R.string.discard, card, Verdict.Discard, Modifier.align(Alignment.TopEnd))
    }
}

/**
 * Says what letting go would do. It settles down from slightly above and leaves the same way, both gently.
 * It outlives the photo it speaks of, so it never vanishes at once when the next one takes over.
 */
@Composable
private fun SwipeLabel(text: Int, card: SwipeState, verdict: Verdict, modifier: Modifier) {
    val shown by remember(card) { derivedStateOf { card.leaning == verdict } }
    val visibility by animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 260 else 300, easing = FastOutSlowInEasing), label = "swipe label")
    Surface(
        modifier.padding(16.dp).graphicsLayer {
            alpha = visibility
            val scale = 0.82f + 0.18f * visibility
            scaleX = scale
            scaleY = scale
            translationY = (visibility - 1) * 14.dp.toPx()
        }.clearAndSetSemantics {},
        color = MaterialTheme.colorScheme.inverseSurface, shape = CircleShape,
    ) { Text(stringResource(text), Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.titleMedium) }
}

/** The size in the index can be the one before rotation: only the picture tells its real shape. */
private fun shapeOf(picture: Bitmap?) = (picture?.let { it.width.toFloat() / it.height } ?: 0.75f).coerceIn(0.4f, 2.5f)

/** Two blank prints that stick out under [item], to show that there are more. */
@Composable
private fun Prints(item: MediaItem, modifier: Modifier, visibility: () -> Float) = Box(modifier.aspectRatio(shapeOf(rememberPicture(item, 512)))) {
    for (angle in floatArrayOf(3f, -2f)) Box(
        Modifier.fillMaxSize().graphicsLayer { rotationZ = angle; alpha = visibility() }.background(Color(0xB3FFFAF6), RoundedCornerShape(24.dp)),
    )
}

/**
 * The photo like a print on a pile, whole: nothing is cropped when deciding what to throw away.
 * At [depth] 0 it follows the finger, at 1 it waits under it, and deeper it is only read ahead.
 */
@Composable
private fun PhotoCard(item: MediaItem, depth: Int, top: SwipeState, modifier: Modifier) {
    // The small picture is ready long before the sharp one, and holds its place.
    val small = rememberPicture(item, 512)
    val picture = rememberPicture(item, CARD_SIDE) ?: small
    // Only the first photo of the sitting has to appear: the others were already there.
    val rising = remember { Animatable(if (depth == 0 && !top.returns) 0f else 1f) }
    LaunchedEffect(Unit) { rising.animateTo(1f, Motion.out(260)) }
    val shape = RoundedCornerShape(24.dp)
    val description = describe(item)
    val moved: GraphicsLayerScope.() -> Unit = {
        val scale: Float
        if (depth == 0) {
            translationX = top.offset
            rotationZ = top.offset / top.width * 6
            scale = 0.94f + 0.06f * rising.value
            alpha = rising.value
        } else {
            // Hidden while it is covered, as a print of another shape would stick out.
            scale = 0.94f + 0.06f * top.uncovers
            alpha = if (depth == 1) (top.uncovers * 6).coerceAtMost(1f) else 0f
        }
        scaleX = scale
        scaleY = scale
    }
    Box(modifier.then(if (depth > 0) Modifier.clearAndSetSemantics {} else Modifier).aspectRatio(shapeOf(small))) {
        Box(Modifier.fillMaxSize().graphicsLayer(moved).clip(shape).background(Color.White).semantics { contentDescription = description }) {
            if (picture != null) Image(
                picture.asImageBitmap(), null, Modifier.fillMaxSize().padding(5.dp).clip(RoundedCornerShape(19.dp)).background(Palette.Rug),
                contentScale = ContentScale.Fit,
            )
            Text(
                stringResource(R.string.lot_detail, formatDate(item.takenAt), formatSize(item.sizeBytes)),
                Modifier.align(Alignment.BottomStart).padding(16.dp).background(Color(0xB8231C47), CircleShape).padding(14.dp, 8.dp),
                color = Color.White, style = MaterialTheme.typography.labelMedium,
            )
            if (item.kind == MediaKind.Video) PlayButton(item, Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun PlayButton(item: MediaItem, modifier: Modifier) {
    val context = LocalContext.current
    val noPlayer = stringResource(R.string.sort_no_player)
    FilledIconButton(
        {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(item.uri(), "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, noPlayer, Toast.LENGTH_LONG).show()
            }
        },
        modifier.size(72.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xB8231C47), contentColor = Color.White),
    ) { Icon(painterResource(R.drawable.ic_play), stringResource(R.string.sort_play), Modifier.size(32.dp)) }
}

@Composable
private fun Finished(
    lot: LotId, state: SortState.Finished, haze: HazeState, onBack: () -> Unit, onReview: () -> Unit, onWall: (List<Long>) -> Unit, next: List<NextStep>,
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
        if (state.kept > 0) {
            val hang = NextStep(R.string.wall_hang, R.drawable.ic_photo, onWall)
            StepTiles(next + hang, Modifier.padding(top = if (state.discarded > 0) 12.dp else 0.dp)) { it.open(state.keptIds) }
        }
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
