package fr.bajou.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface SortState {
    data object Loading : SortState
    data class Sorting(val item: MediaItem, val position: Int, val total: Int, val canUndo: Boolean) : SortState
    data class Finished(
        val keptIds: List<Long>, val discarded: Int, val canUndo: Boolean,
        /** The room when the sitting started, then now: the screen shows it changing from one to the other. */
        val before: RoomState, val after: RoomState, val wall: List<MediaItem> = emptyList(),
    ) : SortState {
        val kept get() = keptIds.size
    }
}

/** What a feature offers to do with the files just kept. */
class NextStep(@StringRes val label: Int, val open: (keptIds: List<Long>) -> Unit)

@Composable
fun nextSteps(features: List<Feature>, navigator: Navigator) = features.mapNotNull { it.afterSorting }.mapNotNull { after ->
    val visible by after.visible.collectAsStateWithLifecycle(false)
    if (visible) NextStep(after.label) { navigator.replace(after.route(it)) } else null
}

class SortViewModel(private val triage: Triage, wall: Wall, lot: LotId) : ViewModel() {
    private lateinit var before: RoomState
    private val session = MutableStateFlow<SortSession?>(null)

    val state = combine(triage.overview, session, wall.photos) { overview, session, photos ->
        if (session == null) return@combine SortState.Loading
        val item = session.current(overview)
        val canUndo = session.history.isNotEmpty()
        if (item == null) SortState.Finished(session.history.filter { overview.verdicts[it] == Verdict.Keep }.map { it.id }, session.count(overview, Verdict.Discard), canUndo, before, overview.room, photos)
        else SortState.Sorting(item, session.queue.indexOf(item) + 1, session.queue.size, canUndo)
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
    if (state is SortState.Finished) {
        var changed by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) { changed = true }
        RoomBackground(if (changed) state.after else state.before, state.wall) { haze ->
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Header(lot, onBack)
                Finished(lot, state, haze, onUndo, onBack, onReview, onWall, next)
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
    Progress(state)
    Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp, 20.dp)) {
        key(item.key) { SwipeCard(item, last = state.position == state.total, Modifier.fillMaxSize()) { onDecide(item, it) } }
    }
    for (extra in extras) extra(item) { onDecide(item, Verdict.Keep) }
    Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 12.dp), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        RoundButton(R.drawable.ic_close, R.string.discard, 72.dp, Palette.Rug, Palette.Ink) { onDecide(item, Verdict.Discard) }
        RoundButton(R.drawable.ic_undo, R.string.undo, 52.dp, Glass.Evening.pane, Color.White, state.canUndo, onUndo)
        RoundButton(R.drawable.ic_check, R.string.keep, 72.dp, Palette.Honey, Palette.Ink) { onDecide(item, Verdict.Keep) }
    }
}

/** The word stays under the icon: nobody should have to guess what a cross does to a photo. */
@Composable
private fun RoundButton(
    @DrawableRes icon: Int, @StringRes label: Int, size: Dp, color: Color, tint: Color, enabled: Boolean = true, onClick: () -> Unit,
) = Column(
    Modifier.widthIn(min = 84.dp).clip(RoundedCornerShape(20.dp)).clickable(enabled, role = Role.Button, onClick = onClick)
        .padding(4.dp).alpha(if (enabled) 1f else 0.45f),
    Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
) {
    Box(Modifier.size(size).background(color, CircleShape), Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(28.dp), tint = tint) }
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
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
            Text(plural(R.plurals.sort_left, state.total - state.position + 1), color = Palette.Ink, style = MaterialTheme.typography.titleMedium)
            ProgressBar(shown, Glass.Day, Modifier.fillMaxWidth())
        }
    }
}

/** Swipe right to keep, left to discard. The buttons below do the same without any gesture. */
@Composable
private fun SwipeCard(item: MediaItem, last: Boolean, modifier: Modifier, onDecide: (Verdict) -> Unit) {
    val scope = rememberCoroutineScope()
    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(1) }
    var settling by remember { mutableStateOf<Job?>(null) }
    Box(
        modifier.onSizeChanged { width = it.width.coerceAtLeast(1) }.draggable(
            rememberDraggableState { offset += it }, Orientation.Horizontal,
            onDragStarted = { settling?.cancel() },
            onDragStopped = { velocity ->
                val side = sign(offset)
                val far = abs(offset) > width * 0.35f
                val flick = abs(velocity) > width * 2 && sign(velocity) == side
                settling = scope.launch {
                    if (far || flick) {
                        animate(offset, side * width * 1.2f, animationSpec = tween(150)) { value, _ -> offset = value }
                        onDecide(if (side > 0) Verdict.Keep else Verdict.Discard)
                    } else animate(offset, 0f, velocity, spring(stiffness = Spring.StiffnessMediumLow)) { value, _ -> offset = value }
                }
            },
        ),
    ) {
        PhotoCard(item, last, Modifier.align(Alignment.Center)) { translationX = offset; rotationZ = offset / width * 6 }
        SwipeLabel(R.string.keep, Modifier.align(Alignment.TopStart)) { (offset / width * 4).coerceIn(0f, 1f) }
        SwipeLabel(R.string.discard, Modifier.align(Alignment.TopEnd)) { (-offset / width * 4).coerceIn(0f, 1f) }
    }
}

@Composable
private fun SwipeLabel(text: Int, modifier: Modifier, visibility: () -> Float) = Surface(
    modifier.padding(16.dp).graphicsLayer { alpha = visibility() }.clearAndSetSemantics {},
    color = MaterialTheme.colorScheme.inverseSurface, shape = CircleShape,
) { Text(stringResource(text), Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.titleMedium) }

/** The photo like a print on a pile, whole: nothing is cropped when deciding what to throw away. */
@Composable
private fun PhotoCard(item: MediaItem, last: Boolean, modifier: Modifier, moved: GraphicsLayerScope.() -> Unit) {
    val picture = rememberPicture(item, 1600)
    // The size in the index can be the one before rotation: only the picture tells its real shape.
    val ratio = picture?.let { it.width.toFloat() / it.height } ?: 0.75f
    val shape = RoundedCornerShape(24.dp)
    val description = describe(item)
    Box(modifier.aspectRatio(ratio.coerceIn(0.4f, 2.5f))) {
        if (!last) for (angle in floatArrayOf(3f, -2f)) Box(
            Modifier.fillMaxSize().graphicsLayer { rotationZ = angle }.background(Color(0xB3FFFAF6), shape),
        )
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
    lot: LotId, state: SortState.Finished, haze: HazeState, onUndo: () -> Unit,
    onBack: () -> Unit, onReview: () -> Unit, onWall: (List<Long>) -> Unit, next: List<NextStep>,
) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), reverseScrolling = true).padding(12.dp), Arrangement.Bottom) {
    Column(Modifier.fillMaxWidth().glass(Glass.Evening, RoundedCornerShape(32.dp), haze).padding(20.dp)) {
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
        Spacer(Modifier.height(24.dp))
        // One filled button: what is waiting to leave comes first, then the reward.
        val hang = stringResource(R.string.wall_hang)
        if (state.discarded > 0) MainButton(stringResource(R.string.sort_review), onClick = onReview)
        else if (state.kept > 0) MainButton(hang) { onWall(state.keptIds) }
        if (state.kept > 0) {
            for (step in next) QuietButton(stringResource(step.label)) { step.open(state.keptIds) }
            if (state.discarded > 0) QuietButton(hang) { onWall(state.keptIds) }
        }
        if (state.canUndo) QuietButton(stringResource(R.string.sort_undo_last), onClick = onUndo)
        QuietButton(stringResource(R.string.done), onClick = onBack)
    }
}
