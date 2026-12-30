package fr.bajou.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.chrisbanes.haze.HazeState
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.Room
import fr.bajou.core.triage.SortSession
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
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
    data class Finished(val keptIds: List<Long>, val discarded: Int, val canUndo: Boolean) : SortState {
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

class SortViewModel(private val triage: Triage, lot: LotId) : ViewModel() {
    private val session = MutableStateFlow<SortSession?>(null)

    val state = combine(triage.overview, session) { overview, session ->
        if (session == null) return@combine SortState.Loading
        val item = session.current(overview)
        val canUndo = session.history.isNotEmpty()
        if (item == null) SortState.Finished(session.history.filter { overview.verdicts[it] == Verdict.Keep }.map { it.id }, session.count(overview, Verdict.Discard), canUndo)
        else SortState.Sorting(item, session.queue.indexOf(item) + 1, session.queue.size, canUndo)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SortState.Loading)

    init {
        viewModelScope.launch { session.value = SortSession(triage.overview.first().lot(lot)?.items.orEmpty()) }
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
    whileSorting: List<SortingExtra> = emptyList(), next: List<NextStep> = emptyList(),
) = EveningTheme {
    if (state is SortState.Finished) RoomBackground(if (state.discarded > 0) Room.Fresh else Room.Tidy) { haze ->
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Header(lot, state.canUndo, onUndo, onBack)
            Finished(state, haze, onBack, onReview, next)
        }
    } else BlurredRoom {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Header(lot, (state as? SortState.Sorting)?.canUndo ?: false, onUndo, onBack)
            if (state is SortState.Sorting) Sorting(state, onDecide, whileSorting) else Loading()
        }
    }
}

@Composable
private fun Header(lot: LotId, canUndo: Boolean, onUndo: () -> Unit, onBack: () -> Unit) = ScreenHeader(lotName(lot), onBack) {
    TextButton(
        onUndo, Modifier.heightIn(min = 48.dp), enabled = canUndo, colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
    ) { Text(stringResource(R.string.undo)) }
}

@Composable
private fun Sorting(state: SortState.Sorting, onDecide: (MediaItem, Verdict) -> Unit, extras: List<SortingExtra>) = Column {
    val item = state.item
    Progress(state)
    key(item.key) { SwipeCard(item, Modifier.weight(1f).fillMaxWidth().padding(16.dp)) { onDecide(item, it) } }
    Text(
        stringResource(R.string.lot_detail, formatDate(item.takenAt), formatSize(item.sizeBytes)),
        Modifier.fillMaxWidth().padding(horizontal = 16.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
    )
    if (item.kind == MediaKind.Video) PlayButton(item, Modifier.align(Alignment.CenterHorizontally))
    for (extra in extras) extra(item) { onDecide(item, Verdict.Keep) }
    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp)) {
        val shape = Modifier.weight(1f).heightIn(min = 58.dp)
        val cream = ButtonDefaults.buttonColors(containerColor = Palette.Rug, contentColor = Palette.Ink)
        Button({ onDecide(item, Verdict.Discard) }, shape, colors = cream) { Text(stringResource(R.string.discard)) }
        Button({ onDecide(item, Verdict.Keep) }, shape) { Text(stringResource(R.string.keep)) }
    }
}

/** Keeping and discarding empty the hamster's cheeks just the same: the app never pushes to discard. */
@Composable
private fun Progress(state: SortState.Sorting) {
    val done = (state.position - 1f) / state.total
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(Color(0xE6FFFAF6), RoundedCornerShape(24.dp)).padding(12.dp, 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Image(painterResource(if (done < 0.5f) R.drawable.hamster_full else R.drawable.hamster_half), null, Modifier.size(56.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.sort_position, state.position, state.total),
                color = Palette.Ink, style = MaterialTheme.typography.titleMedium,
            )
            ProgressBar(done, Glass.Day, Modifier.fillMaxWidth())
        }
    }
}

/** Swipe right to keep, left to discard. The buttons below do the same without any gesture. */
@Composable
private fun SwipeCard(item: MediaItem, modifier: Modifier, onDecide: (Verdict) -> Unit) {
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
        MediaPicture(item, 1600, Modifier.fillMaxSize().graphicsLayer { translationX = offset; rotationZ = offset / width * 6 })
        SwipeLabel(R.string.keep, Modifier.align(Alignment.TopStart)) { (offset / width * 4).coerceIn(0f, 1f) }
        SwipeLabel(R.string.discard, Modifier.align(Alignment.TopEnd)) { (-offset / width * 4).coerceIn(0f, 1f) }
    }
}

@Composable
private fun SwipeLabel(text: Int, modifier: Modifier, visibility: () -> Float) = Surface(
    modifier.padding(16.dp).graphicsLayer { alpha = visibility() }.clearAndSetSemantics {},
    color = MaterialTheme.colorScheme.inverseSurface, shape = CircleShape,
) { Text(stringResource(text), Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.titleMedium) }

@Composable
private fun PlayButton(item: MediaItem, modifier: Modifier) {
    val context = LocalContext.current
    val noPlayer = stringResource(R.string.sort_no_player)
    TextButton({
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(item.uri(), "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, noPlayer, Toast.LENGTH_LONG).show()
        }
    }, modifier.heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.sort_play)) }
}

@Composable
private fun Finished(state: SortState.Finished, haze: HazeState, onBack: () -> Unit, onReview: () -> Unit, next: List<NextStep>) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState(), reverseScrolling = true).padding(12.dp), Arrangement.Bottom,
) {
    Column(Modifier.fillMaxWidth().glass(Glass.Evening, RoundedCornerShape(32.dp), haze).padding(20.dp)) {
        Text(stringResource(R.string.sort_finished), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        if (state.kept > 0) Text(plural(R.plurals.sort_kept, state.kept), style = MaterialTheme.typography.bodyLarge)
        if (state.discarded > 0) Text(plural(R.plurals.sort_discarded, state.discarded), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(24.dp))
        if (state.kept > 0) for (step in next) TextButton(
            { step.open(state.keptIds) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
        ) { Text(stringResource(step.label)) }
        if (state.discarded > 0) {
            MainButton(stringResource(R.string.sort_review), onClick = onReview)
            Spacer(Modifier.height(8.dp))
            TextButton(
                onBack, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
            ) { Text(stringResource(R.string.done)) }
        } else MainButton(stringResource(R.string.done), onClick = onBack)
    }
}
