package fr.bajou.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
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
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.core.triage.Verdict
import fr.bajou.data.uri
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private const val CARD_SIDE = 1600

/** Where the photo on top of the pile is. The buttons throw it the same way as the finger. */
@Stable
internal class SwipeState(private val scope: CoroutineScope, private val widthOf: () -> Int, back: Verdict?, private val onDecide: (Verdict) -> Unit) {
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
internal fun Pile(state: SortState.Sorting, card: SwipeState, modifier: Modifier) {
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
        // No condition inside the loop: it would hide the key, and the prints of the next photo would start again, in a wrong shape for one frame.
        for (depth in pile.indices.take(2).filter { state.position + it < state.total }) key(pile[depth].key) {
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
