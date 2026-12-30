package fr.bajou.app.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEvent

/** The curves and durations of the whole app. Android's "remove animations" setting turns all of them off. */
object Motion {
    /** Starts at once, settles gently: for whatever answers a touch or appears. */
    val Out: Easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

    /** For large panes that cross the screen. */
    val Pane: Easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    fun <T> out(millis: Int = 220, delay: Int = 0): FiniteAnimationSpec<T> = tween(millis, delay, Out)
}

private const val PAGE_MILLIS = 380
private const val DIMMED = 0.55f

/** The new page comes in from the right, over the one it covers. */
internal fun pageOpens() = ContentTransform(
    slideInHorizontally(tween(PAGE_MILLIS, easing = Motion.Pane)) { it },
    slideOutHorizontally(tween(PAGE_MILLIS, easing = Motion.Pane)) { -it / 4 } + fadeOut(tween(PAGE_MILLIS), DIMMED),
)

/** The page leaves the way it came. */
internal fun pageCloses() = pageLeaves(1, PAGE_MILLIS, Motion.Pane)

/**
 * The page stays under the finger: linear, and towards the side the finger goes to.
 * The library's own effect shrinks the page to the middle of the screen instead.
 */
internal fun pageFollowsFinger(@NavigationEvent.SwipeEdge edge: Int) = pageLeaves(if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1, 300, LinearEasing)

private fun pageLeaves(side: Int, millis: Int, easing: Easing) = ContentTransform(
    slideInHorizontally(tween(millis, easing = easing)) { -side * it / 4 } + fadeIn(tween(millis, easing = easing), DIMMED),
    slideOutHorizontally(tween(millis, easing = easing)) { side * it },
)

/** A button gives way under the finger. */
@Composable
fun Modifier.givesWay(source: InteractionSource, to: Float = 0.97f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) to else 1f, Motion.out(160), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Goes from 0 to 1 the first time the screen shows, never again when coming back to it. */
@Composable
fun rememberOpening(millis: Int = 900): () -> Float {
    var opened by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (opened) 1f else 0f) }
    LaunchedEffect(Unit) {
        opened = true
        progress.animateTo(1f, tween(millis, easing = LinearEasing))
    }
    return { progress.value }
}

/** Rises into place during [opening], [order] steps after the first piece. */
fun Modifier.rises(opening: () -> Float, order: Int = 0) = graphicsLayer {
    val shown = Motion.Out.transform(((opening() - order * 0.07f) / 0.5f).coerceIn(0f, 1f))
    alpha = shown
    translationY = (1 - shown) * 28.dp.toPx()
}

/** A number of bytes that counts up to its value the first time it shows. */
@Composable
fun countedUp(bytes: Long): Long {
    val opening = rememberOpening(1_100)
    return (bytes * Motion.Out.transform(opening()).toDouble()).toLong().let { if (opening() >= 1f) bytes else it }
}
