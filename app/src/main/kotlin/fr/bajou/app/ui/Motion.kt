package fr.bajou.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

/**
 * A button gives way under the finger, then springs back with a light tick. Even the quickest tap shows.
 * It only watches: the button inside still gets the touch. [ticks] is off where something stronger follows.
 */
@Composable
fun Modifier.springy(enabled: Boolean = true, to: Float = 0.95f, ticks: Boolean = true, onTap: () -> Unit = {}): Modifier {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val tapped by rememberUpdatedState(onTap)
    return pointerInput(enabled, to) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, PointerEventPass.Initial)
            // A finger that starts to scroll must not squeeze everything it passes over.
            val press = scope.launch { delay(40); scale.animateTo(to, Motion.out(90)) }
            var lifted = false
            try {
                lifted = waitForUpOrCancellation(PointerEventPass.Initial) != null
            } finally {
                scope.launch {
                    if (lifted) press.join() else press.cancel()
                    scale.animateTo(1f, spring(0.38f, 650f))
                }
            }
            if (lifted) {
                if (ticks) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                tapped()
            }
        }
    }.graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** Jumps for joy each time [on] changes, never when it first shows. */
@Composable
fun Modifier.hops(on: Any?, strength: Float = 1f): Modifier {
    val hop = remember { Animatable(0f) }
    var last by remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        if (on == last) return@LaunchedEffect
        last = on
        hop.animateTo(0f, spring(0.32f, 420f), initialVelocity = 6f * strength)
    }
    return graphicsLayer {
        scaleX = 1 - hop.value * 0.35f
        scaleY = 1 + hop.value
        transformOrigin = TransformOrigin(0.5f, 1f)
    }
}

/** A glint that crosses the surface each time [on] grows. */
@Composable
fun Modifier.glints(on: Int): Modifier {
    val way = remember { Animatable(1f) }
    LaunchedEffect(on) { if (on > 0) { way.snapTo(0f); way.animateTo(1f, tween(520, easing = Motion.Out)) } }
    return drawWithContent {
        drawContent()
        if (way.value >= 1f) return@drawWithContent
        val band = size.height * 1.2f
        val x = -band + (size.width + 2 * band) * way.value
        val shine = Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f), Color.Transparent), Offset(x - band / 2, 0f), Offset(x + band / 2, size.height * 0.4f))
        drawRect(shine)
    }
}

/** Text whose new value pushes the old one up. */
@Composable
fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) = AnimatedContent(
    text, modifier, { (slideInVertically(Motion.out(240)) { it * 2 / 3 } + fadeIn(Motion.out(200))) togetherWith (slideOutVertically(Motion.out(160)) { -it / 2 } + fadeOut(Motion.out(110))) },
    label = "rolling",
) { Text(it, color = color, style = style) }

/** Celebrates the end of a task, once: paper falls, the phone taps, and Bajou jumps if it is in the room behind. */
@Composable
fun Celebrate(worth: Boolean) {
    var done by rememberSaveable { mutableStateOf(false) }
    val sparks = LocalSparks.current
    val haptics = LocalHapticFeedback.current
    val poke = LocalPoke.current
    val window = LocalWindowInfo.current
    LaunchedEffect(worth) {
        if (!worth || done) return@LaunchedEffect
        done = true
        // The page finishes sliding in first.
        delay(320)
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        sparks.burst(Burst.Party, window.containerSize.let { Offset(it.width / 2f, it.height * 0.62f) })
        poke()
        delay(1_000)
        poke()
    }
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

/** A whole page that takes the place of another one without moving: the new one appears over the old one, which stays whole until then. */
@Composable
fun <T> Scenes(state: T, key: (T) -> Any?, content: @Composable (T) -> Unit) = AnimatedContent(
    state, Modifier, { fadeIn(Motion.out(450)) togetherWith ExitTransition.KeepUntilTransitionsFinished }, contentKey = key, label = "scenes",
) { content(it) }

/** One step of a page after the other: the old one fades, the new one settles in its place. Only a new [key] counts as a step. */
@Composable
fun <T> Steps(state: T, modifier: Modifier = Modifier, key: (T) -> Any?, content: @Composable (T) -> Unit) = AnimatedContent(
    state, modifier, {
        (fadeIn(Motion.out(320, 60)) + scaleIn(Motion.out(420, 60), 0.96f)) togetherWith fadeOut(Motion.out(180)) using SizeTransform(clip = false) { _, _ -> Motion.out(320) }
    },
    contentKey = key, label = "steps",
) { content(it) }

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

/** A number of bytes that runs to its new value each time it changes. */
@Composable
fun counting(bytes: Long): Long {
    val from = remember { mutableLongStateOf(bytes) }
    val way = remember { Animatable(1f) }
    val shown = if (way.value >= 1f) from.longValue else from.longValue + ((bytes - from.longValue) * way.value.toDouble()).toLong()
    LaunchedEffect(bytes) {
        if (bytes == from.longValue) return@LaunchedEffect
        from.longValue = shown
        way.snapTo(0f)
        way.animateTo(1f, Motion.out(600))
        from.longValue = bytes
    }
    return shown
}
