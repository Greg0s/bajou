package fr.bajou.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.Wall
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What [frame] can hold. [choices] are fixed when it opens, so that hanging a photo does not move the others under the finger. */
data class FramePick(val frame: Int, val wasEmpty: Boolean, val choices: List<MediaItem>)

/** What the person can do with the photos on the wall. */
interface FrameActions {
    fun open(frame: Int)
    fun close()
    fun hang(item: MediaItem)
    fun takeDown(item: MediaItem)
}

class FramePicker(private val wall: Wall, private val scope: CoroutineScope) : FrameActions {
    private val opened = MutableStateFlow<FramePick?>(null)
    val pick = opened.asStateFlow()

    override fun open(frame: Int) {
        scope.launch { opened.value = FramePick(frame, frame >= wall.photos.first().size, wall.choices(frame).first()) }
    }

    override fun close() { opened.value = null }

    override fun hang(item: MediaItem) {
        val frame = opened.value?.frame ?: return
        scope.launch { wall.hang(item, frame) }
    }

    override fun takeDown(item: MediaItem) {
        close()
        scope.launch { wall.takeDown(item) }
    }
}

/** The frame just touched: it offers to change its photo for a few seconds, then the wall is only a wall again. */
@Stable
internal class FrameTouch(val change: FrameChange, val offered: Int?)

@Composable
internal fun rememberFrameTouch(state: HomeState, actions: FrameActions): FrameTouch {
    // An array, never equal to another one: a second touch starts the time again.
    var touched by remember { mutableStateOf<IntArray?>(null) }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(touched) {
        if (touched == null) return@LaunchedEffect
        delay(accessibility?.calculateRecommendedTimeoutMillis(OFFER_MILLIS, containsIcons = true, containsText = true, containsControls = true) ?: OFFER_MILLIS)
        touched = null
    }
    val offered = touched?.get(0)?.takeIf { it < state.wall.size && state.pick == null }
    val change = FrameChange(state.emptyFrame, state.pick?.frame ?: offered) { frame ->
        touched = if (frame != null && frame < state.wall.size) intArrayOf(frame) else null
        // An empty frame has only one use.
        if (frame == state.wall.size) actions.open(frame)
    }
    return FrameTouch(change, offered)
}

private const val OFFER_MILLIS = 4_000L

/** What lies over the frames of the room: the offer to change the one that was touched, and a way in for screen readers, which skip the room. */
@Composable
internal fun FrameButtons(art: RoomArt, state: HomeState, touch: FrameTouch, actions: FrameActions) {
    val view = LocalRoomView.current
    val change = stringResource(R.string.frame_change)
    val hang = stringResource(R.string.frame_hang_title)
    for (i in 0 until state.wall.size.coerceAtMost(art.frames.size) + if (state.emptyFrame) 1 else 0) {
        val held = state.wall.getOrNull(i)
        val name = if (held != null) stringResource(R.string.frame_holds, describe(held)) else stringResource(R.string.frame_empty)
        // It takes no touch itself: the room answers, and makes the frame swing.
        Spacer(
            Modifier.over(art, view, i) { frame -> Constraints.fixed(frame.width.roundToInt(), frame.height.roundToInt()) to { _ -> frame.topLeft } }
                .semantics { contentDescription = name; role = Role.Button; onClick(if (held != null) change else hang) { actions.open(i); true } },
        )
    }
    var last by remember { mutableStateOf(0) }
    if (touch.offered != null) last = touch.offered
    val origin = TransformOrigin(0.5f, 1f)
    AnimatedVisibility(
        touch.offered != null,
        Modifier.over(art, view, last) { frame -> Constraints() to { size -> Offset(frame.center.x - size.width / 2, frame.top - size.height) } },
        enter = fadeIn(Motion.out(160)) + scaleIn(Motion.out(220), 0.95f, origin), exit = fadeOut(Motion.out(140)) + scaleOut(Motion.out(140), 0.97f, origin),
    ) {
        Surface(
            { actions.open(last) },
            Modifier.padding(16.dp, 8.dp, 16.dp, 12.dp).springy()
                .drawBehind {
                    // The point towards the frame.
                    val side = 12.dp.toPx()
                    rotate(45f, Offset(size.width / 2, size.height - 2.dp.toPx())) {
                        drawRoundRect(Palette.Paper, Offset((size.width - side) / 2, size.height - 2.dp.toPx() - side / 2), Size(side, side), CornerRadius(2.dp.toPx()))
                    }
                },
            shape = CircleShape, color = Palette.Paper, contentColor = Palette.Ink,
        ) {
            Row(Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_photo), null, Modifier.size(20.dp))
                Text(change, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** Measures and places a piece from where [frame] is on screen. Followed while placing, so a panel that moves costs no composition. */
private fun Modifier.over(art: RoomArt, view: RoomView, frame: Int, place: (Rect) -> Pair<Constraints, (Size) -> Offset>) = layout { measurable, room ->
    val width = room.maxWidth
    val height = room.maxHeight
    val (constraints, at) = place(art.frameOnScreen(frame, width.toFloat(), height.toFloat(), view))
    val piece = measurable.measure(constraints)
    layout(width, height) { at(Size(piece.width.toFloat(), piece.height.toFloat())).let { piece.place(it.x.roundToInt(), it.y.roundToInt()) } }
}

/** Small on purpose: one row of photos for one frame, and the wall in sight above it. Each tap shows there at once. */
@Composable
internal fun BoxScope.FrameSheet(state: HomeState, haze: HazeState, actions: FrameActions) {
    BackHandler(state.pick != null, actions::close)
    // What it showed stays while it leaves.
    var last by remember { mutableStateOf(state.pick) }
    if (state.pick != null) last = state.pick
    AnimatedVisibility(state.pick != null, enter = fadeIn(Motion.out(260)), exit = fadeOut(Motion.out(200))) {
        Box(Modifier.fillMaxSize().background(Palette.Ink.copy(alpha = 0.3f)).pointerInput(actions) { detectTapGestures { actions.close() } })
    }
    AnimatedVisibility(
        state.pick != null, Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(Motion.out(320)) { it / 3 } + fadeIn(Motion.out(200)), exit = slideOutVertically(Motion.out(200)) { it / 4 } + fadeOut(Motion.out(160)),
    ) { last?.let { EveningTheme { Sheet(it, state.wall.getOrNull(it.frame), haze, actions) } } }
}

@Composable
private fun Sheet(pick: FramePick, held: MediaItem?, haze: HazeState, actions: FrameActions) {
    val title = stringResource(if (pick.wasEmpty) R.string.frame_hang_title else R.string.frame_change_title)
    Column(
        Modifier.safeDrawingPadding().padding(12.dp).fillMaxWidth().glass(Glass.Evening, RoundedCornerShape(32.dp), haze)
            .pointerInput(Unit) { detectTapGestures {} }.semantics { paneTitle = title }.animateContentSize(Motion.out(240)).padding(vertical = 12.dp),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            IconButton(actions::close, Modifier.springy(to = 0.92f)) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close)) }
        }
        LazyRow(Modifier.padding(vertical = 8.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(pick.choices, key = { it.id }) { item -> SelectableTile(item, item.key == held?.key, Modifier.size(96.dp)) { actions.hang(item) } }
        }
        if (held != null) QuietButton(stringResource(R.string.frame_take_down), Modifier.padding(horizontal = 20.dp)) { actions.takeDown(held) }
    }
}
