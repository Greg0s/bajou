package fr.bajou.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.RoomState
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.Wall
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [rows] keeps the files the person takes back, so that a wrong tap can be undone. */
data class ReviewState(
    val rows: List<Row>, val trashed: Int, val trashedBytes: Long,
    val room: RoomState, val wall: List<MediaItem> = emptyList(), val canHang: Boolean = false,
) {
    data class Row(val item: MediaItem, val discard: Boolean)

    val toDiscard = rows.filter { it.discard }.map { it.item }

    /** Files taken back do not hold the screen once the others are in the trash. */
    val done = rows.isEmpty() || (trashed > 0 && toDiscard.isEmpty())
}

class ReviewViewModel(private val triage: Triage, wall: Wall) : ViewModel() {
    private val shown = MutableStateFlow<List<MediaItem>?>(null)
    private val trashed = MutableStateFlow(emptyList<MediaItem>())
    private var requested = emptyList<MediaItem>()

    /** Null until the library has been read. A file that left has no verdict any more, and disappears. */
    val state = combine(triage.overview, shown, trashed, wall.photos, wall.choices(emptySet())) { overview, shown, trashed, photos, choices ->
        val rows = shown?.mapNotNull { item -> overview.verdicts[item.key]?.let { ReviewState.Row(item, it == Verdict.Discard) } }
        rows?.let { ReviewState(it, trashed.size, trashed.sumOf(MediaItem::sizeBytes), overview.room, photos, choices.isNotEmpty()) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { shown.value = triage.overview.first().toDiscard }
    }

    fun toggle(row: ReviewState.Row) {
        viewModelScope.launch { triage.decide(row.item, if (row.discard) Verdict.Keep else Verdict.Discard) }
    }

    /** The files to send to the trash now. Beyond the system limit, the others stay on screen for another round. */
    fun requestTrash(): List<MediaItem> =
        state.value?.toDiscard.orEmpty().take(MediaRequests.MAX_ITEMS).also { requested = it }

    fun trashAnswered() {
        viewModelScope.launch {
            val asked = requested
            val gone = triage.settleTrashed(asked.mapTo(HashSet()) { it.key })
            trashed.update { before -> before + asked.filter { it.key in gone } }
        }
    }
}

@Composable
fun ReviewScreen(state: ReviewState?, onToggle: (ReviewState.Row) -> Unit, onBack: () -> Unit, onConfirm: () -> Unit, onWall: () -> Unit) =
    Scenes(state, key = { it?.done == true }) { if (it != null && it.done) Done(it, onBack, onWall) else Checking(it, onToggle, onBack, onConfirm) }

@Composable
private fun Checking(state: ReviewState?, onToggle: (ReviewState.Row) -> Unit, onBack: () -> Unit, onConfirm: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenHeader(stringResource(R.string.review_title), onBack)
        when {
            state == null -> Loading()
            else -> {
                Text(stringResource(R.string.review_help), Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp), style = MaterialTheme.typography.bodyLarge)
                LazyVerticalGrid(
                    GridCells.Adaptive(104.dp), Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                ) { items(state.rows, key = { it.item.id }) { Tile(it, Modifier.animateItem()) { onToggle(it) } } }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val size = formatSize(state.toDiscard.sumOf { it.sizeBytes })
                    Text(stringResource(R.string.review_trash_info, size), style = MaterialTheme.typography.bodyMedium)
                    MainButton(plural(R.plurals.review_confirm, state.toDiscard.size), enabled = state.toDiscard.isNotEmpty(), onClick = onConfirm)
                }
            }
        }
    }
}

@Composable
private fun Tile(row: ReviewState.Row, modifier: Modifier, onToggle: () -> Unit) {
    val strength by animateFloatAsState(if (row.discard) 1f else 0.4f, Motion.out(), label = "verdict")
    val label = stringResource(if (row.discard) R.string.discard else R.string.keep)
    Box(
        modifier.aspectRatio(1f).springy(to = 0.92f).clip(RoundedCornerShape(12.dp))
            .toggleable(row.discard, role = Role.Checkbox) { onToggle() }.semantics { stateDescription = label },
    ) {
        MediaPicture(
            row.item, 320, Modifier.fillMaxSize().graphicsLayer { alpha = strength }, crop = true,
            placeholder = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        if (!row.discard) Text(
            label, Modifier.align(Alignment.Center).background(MaterialTheme.colorScheme.inverseSurface, CircleShape).padding(12.dp, 6.dp),
            color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** What was thrown away has left the room. The place itself comes back once the trash is emptied, and the text says so. */
@Composable
private fun Done(state: ReviewState, onBack: () -> Unit, onWall: () -> Unit) = EveningTheme {
    RoomBackground(state.room, state.wall) { haze ->
        Celebrate(state.trashed > 0)
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState(), reverseScrolling = true).padding(12.dp), Arrangement.Bottom) {
            Column(Modifier.fillMaxWidth().roomPanel(Glass.Evening, haze).padding(20.dp)) {
                if (state.trashed > 0) {
                    Text(
                        stringResource(R.string.review_trashed_size, formatSize(countedUp(state.trashedBytes))),
                        Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    if (state.trashed > 0) plural(R.plurals.review_trashed, state.trashed) else stringResource(R.string.review_nothing),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(24.dp))
                MainButton(stringResource(R.string.done), onClick = onBack)
                if (state.canHang) QuietButton(stringResource(R.string.wall_hang), onClick = onWall)
            }
        }
    }
}
